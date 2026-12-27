package com.yolasistani.nav.data.routing

import com.yolasistani.nav.data.demo.DemoNetworkData
import com.yolasistani.nav.domain.engine.ConstraintAvoidanceEngine
import com.yolasistani.nav.domain.engine.ConstraintEvaluation
import com.yolasistani.nav.domain.model.AvoidedHazard
import com.yolasistani.nav.domain.model.HazardType
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapHazard
import com.yolasistani.nav.domain.model.ManeuverType
import com.yolasistani.nav.domain.model.RoadEdge
import com.yolasistani.nav.domain.model.RoadNode
import com.yolasistani.nav.domain.model.RouteOption
import com.yolasistani.nav.domain.model.RouteResult
import com.yolasistani.nav.domain.model.RouteSource
import com.yolasistani.nav.domain.model.RouteStep
import com.yolasistani.nav.domain.model.RouteViolation
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.summarizeAvoidedHazards
import com.yolasistani.nav.domain.repository.RouteRequest
import com.yolasistani.nav.domain.repository.RoutingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.PriorityQueue
import kotlin.math.abs

/**
 * İnternet gerektirmeyen demo rota motoru:
 *  - Demo ağı üzerinde Dijkstra ile en kısa/en hızlı rotayı bulur
 *  - ConstraintAvoidanceEngine ile araca uymayan segmentleri eler
 *  - En güvenli rota + alternatif güvenli rotalar + (varsa) kısıtlı en hızlı rotayı döndürür
 */
class DemoRoutingRepository(
    private val engine: ConstraintAvoidanceEngine = ConstraintAvoidanceEngine()
) : RoutingRepository {

    companion object {
        /** Bir noktanın demo ağına en yakın düğüme bu mesafeden fazla uzak olması "kapsam dışı" sayılır. */
        const val MAX_DEMO_SNAP_METERS = 15_000.0
    }

    private data class Traversal(val edge: RoadEdge, val forward: Boolean)

    private data class PathResult(
        val traversals: List<Traversal>,
        val timeSeconds: Double,
        val cost: Double
    ) {
        val signature: String
            get() = traversals.joinToString(">") { (if (it.forward) "+" else "-") + it.edge.id }
    }

    private data class QueueEntry(val nodeId: String, val cost: Double) : Comparable<QueueEntry> {
        override fun compareTo(other: QueueEntry): Int = cost.compareTo(other.cost)
    }

    override suspend fun calculateRoutes(request: RouteRequest): RouteResult = withContext(Dispatchers.Default) {
        compute(request)
    }

    /** Test edilebilirlik için senkron hesaplama noktası. */
    fun compute(request: RouteRequest): RouteResult {
        val profile = request.profile
        val originNode = request.originNodeId?.let { DemoNetworkData.nodesById[it] }
            ?: DemoNetworkData.nearestNode(request.origin)
        val destNode = request.destinationNodeId?.let { DemoNetworkData.nodesById[it] }
            ?: DemoNetworkData.nearestNode(request.destination)

        // Çevrimdışı demo ağı yalnızca İstanbul merkezini kapsar. Kullanıcı (ör. GPS ile) ağ dışındaysa
        // yüzlerce km'lik uydurma bir "yaklaşma" çizgisi çizmek yerine açık bir uyarı döndür.
        val originSnap = request.origin.distanceMetersTo(originNode.position)
        val destSnap = request.destination.distanceMetersTo(destNode.position)
        if (originSnap > MAX_DEMO_SNAP_METERS || destSnap > MAX_DEMO_SNAP_METERS) {
            return RouteResult(
                options = emptyList(),
                recommendedId = null,
                notice = "Bu konum çevrimdışı demo ağı kapsamı (İstanbul merkez) dışında. Gerçek rota için internet bağlantısıyla Canlı Mod'u kullanın.",
                source = RouteSource.DEMO
            )
        }

        val evalByEdge: Map<String, ConstraintEvaluation> = DemoNetworkData.edges.associate { edge ->
            edge.id to engine.evaluate(
                edge = edge,
                profile = profile,
                hourOfDay = request.hourOfDay,
                nodesById = DemoNetworkData.nodesById,
                hazardsById = DemoNetworkData.hazardsById
            )
        }
        val eliminatedEdgeCount = evalByEdge.values.count { !it.allowed }

        if (originNode.id == destNode.id) {
            return buildTrivialRoute(request, originNode)
        }

        val adjacency = buildAdjacency()
        val timeOf: (RoadEdge) -> Double = { edge -> edge.lengthMeters / (edge.speedKmh / 3.6) }

        // 1) Kısıtlamasız en hızlı rota (kullanıcıya neden kaçınıldığını göstermek için)
        val unrestricted = dijkstra(
            startId = originNode.id,
            goalId = destNode.id,
            adjacency = adjacency,
            allow = { true },
            costOf = { edge -> timeOf(edge) }
        )

        // 2) Aracınız için en güvenli rota (ihlalli segmentler elendi, tercihler maliyetle cezalandı)
        val safeCost: (RoadEdge) -> Double = { edge ->
            timeOf(edge) * evalByEdge.getValue(edge.id).softCostFactor
        }
        val safe = dijkstra(
            startId = originNode.id,
            goalId = destNode.id,
            adjacency = adjacency,
            allow = { edge -> evalByEdge.getValue(edge.id).allowed },
            costOf = safeCost
        )

        if (safe == null) {
            return RouteResult(
                options = emptyList(),
                recommendedId = null,
                notice = "Seçili araç profili için güvenli rota bulunamadı. Kısıtlamaları gevşetmeyi deneyin.",
                source = RouteSource.DEMO,
                eliminatedEdgeCount = eliminatedEdgeCount
            )
        }

        // 3) Alternatif güvenli rotalar (önceki rotaların kenarlarını cezalandırarak)
        val alternatives = mutableListOf<PathResult>()
        val seenSignatures = mutableSetOf(safe.signature)
        val penalizedEdges = mutableMapOf<String, Double>()
        safe.traversals.forEach { penalizedEdges[it.edge.id] = 6.0 }

        var foundAlternatives = 0
        while (foundAlternatives < 2) {
            val penalty = penalizedEdges.toMap()
            val candidate = dijkstra(
                startId = originNode.id,
                goalId = destNode.id,
                adjacency = adjacency,
                allow = { edge -> evalByEdge.getValue(edge.id).allowed },
                costOf = { edge -> safeCost(edge) * (penalty[edge.id] ?: 1.0) }
            )
            if (candidate == null || candidate.signature in seenSignatures) break
            seenSignatures.add(candidate.signature)
            alternatives.add(candidate)
            candidate.traversals.forEach { penalizedEdges[it.edge.id] = (penalizedEdges[it.edge.id] ?: 1.0) * 6.0 }
            foundAlternatives++
        }

        // 4) Kısıtlı en hızlı rotanın ihlalleri ve kaçınılan engeller
        val unrestrictedViolations: List<RouteViolation> = unrestricted?.traversals
            ?.flatMap { evalByEdge.getValue(it.edge.id).violations }
            ?.distinctBy { it.hazardId ?: (it.hazardType.name + it.title) }
            ?: emptyList()

        val avoidedHazards: List<AvoidedHazard> = unrestrictedViolations.map { violation ->
            val hazard = violation.hazardId?.let { DemoNetworkData.hazardsById[it] }
                ?: MapHazard(
                    id = violation.hazardId ?: violation.title,
                    position = violation.position,
                    type = violation.hazardType,
                    name = violation.title,
                    description = violation.reason,
                    severity = 2
                )
            AvoidedHazard(hazard, violation.reason)
        }.distinctBy { it.hazard.id }

        val avoidedSummary = summarizeAvoidedHazards(avoidedHazards)

        val options = mutableListOf<RouteOption>()

        options += buildRouteOption(
            id = "safe",
            title = "Aracınız İçin En Güvenli Rota",
            subtitle = if (avoidedHazards.isEmpty()) "Kısıtlama yok • aracınıza uygun" else "Engellerden kaçınılarak hesaplandı",
            path = safe,
            request = request,
            originNode = originNode,
            destNode = destNode,
            evalByEdge = evalByEdge,
            isSafe = true,
            avoidedHazards = avoidedHazards,
            violations = emptyList(),
            summary = avoidedSummary,
            isRecommended = true
        )

        alternatives.forEachIndexed { index, alt ->
            options += buildRouteOption(
                id = "alt_$index",
                title = "Alternatif Güvenli Rota ${index + 1}",
                subtitle = "Kısıtlamalara uygun alternatif",
                path = alt,
                request = request,
                originNode = originNode,
                destNode = destNode,
                evalByEdge = evalByEdge,
                isSafe = true,
                avoidedHazards = emptyList(),
                violations = emptyList(),
                summary = "",
                isRecommended = false
            )
        }

        if (unrestricted != null && unrestricted.signature != safe.signature && unrestricted.signature !in seenSignatures) {
            if (unrestrictedViolations.isNotEmpty()) {
                options += buildRouteOption(
                    id = "fastest_unsafe",
                    title = "En Hızlı Rota",
                    subtitle = "Aracınıza uygun değil • ${unrestrictedViolations.size} kısıtlama ihlali",
                    path = unrestricted,
                    request = request,
                    originNode = originNode,
                    destNode = destNode,
                    evalByEdge = evalByEdge,
                    isSafe = false,
                    avoidedHazards = emptyList(),
                    violations = unrestrictedViolations,
                    summary = "",
                    isRecommended = false,
                    ignoreSoftTimes = true
                )
            } else {
                options += buildRouteOption(
                    id = "fastest_ok",
                    title = "Daha Hızlı Rota",
                    subtitle = "Kısıtlamalara uygun, daha kısa süreli",
                    path = unrestricted,
                    request = request,
                    originNode = originNode,
                    destNode = destNode,
                    evalByEdge = evalByEdge,
                    isSafe = true,
                    avoidedHazards = emptyList(),
                    violations = emptyList(),
                    summary = "",
                    isRecommended = false,
                    ignoreSoftTimes = true
                )
            }
        }

        val notice = if (avoidedHazards.isEmpty()) {
            null
        } else {
            "Alçak geçit/kısıtlama nedeniyle alternatif güvenli rota oluşturuldu."
        }

        return RouteResult(
            options = options,
            recommendedId = "safe",
            notice = notice,
            source = RouteSource.DEMO,
            eliminatedEdgeCount = eliminatedEdgeCount
        )
    }

    private fun buildTrivialRoute(request: RouteRequest, node: RoadNode): RouteResult {
        val distance = request.origin.distanceMetersTo(request.destination)
        val duration = distance / (30.0 / 3.6)
        val steps = listOf(
            RouteStep(
                index = 0,
                maneuver = ManeuverType.DEPART,
                roadName = node.name,
                instruction = "Başlangıç noktasındasınız: ${request.originName}",
                distanceMeters = distance,
                durationSeconds = duration,
                startPoint = request.origin,
                endPoint = request.destination,
                speedLimitKmh = 30,
                warnings = emptyList()
            ),
            RouteStep(
                index = 1,
                maneuver = ManeuverType.ARRIVE,
                roadName = request.destinationName,
                instruction = "Hedefe ulaştınız: ${request.destinationName}",
                distanceMeters = 0.0,
                durationSeconds = 0.0,
                startPoint = request.destination,
                endPoint = request.destination,
                speedLimitKmh = 30,
                warnings = emptyList()
            )
        )
        val option = RouteOption(
            id = "safe",
            title = "Aracınız İçin En Güvenli Rota",
            subtitle = "Başlangıç ve hedef aynı noktada",
            polyline = listOf(request.origin, request.destination),
            steps = steps,
            distanceMeters = distance,
            durationSeconds = duration,
            isSafeForVehicle = true,
            summary = "",
            isRecommended = true,
            source = RouteSource.DEMO
        )
        return RouteResult(listOf(option), "safe", null, RouteSource.DEMO, 0)
    }

    private fun buildAdjacency(): Map<String, List<Traversal>> {
        val map = mutableMapOf<String, MutableList<Traversal>>()
        DemoNetworkData.edges.forEach { edge ->
            map.getOrPut(edge.from) { mutableListOf() }.add(Traversal(edge, true))
            map.getOrPut(edge.to) { mutableListOf() }.add(Traversal(edge, false))
        }
        return map
    }

    private fun dijkstra(
        startId: String,
        goalId: String,
        adjacency: Map<String, List<Traversal>>,
        allow: (RoadEdge) -> Boolean,
        costOf: (RoadEdge) -> Double
    ): PathResult? {
        val bestCost = mutableMapOf<String, Double>()
        val previous = mutableMapOf<String, Pair<String, Traversal>>()
        val queue = PriorityQueue<QueueEntry>()
        bestCost[startId] = 0.0
        queue.add(QueueEntry(startId, 0.0))

        while (queue.isNotEmpty()) {
            val current = queue.poll() ?: break
            val known = bestCost[current.nodeId] ?: Double.MAX_VALUE
            if (current.cost > known + 1e-9) continue
            if (current.nodeId == goalId) break

            val traversals = adjacency[current.nodeId] ?: emptyList()
            for (t in traversals) {
                if (!allow(t.edge)) continue
                val nextNode = if (t.forward) t.edge.to else t.edge.from
                val nextCost = current.cost + costOf(t.edge)
                if (nextCost < (bestCost[nextNode] ?: Double.MAX_VALUE)) {
                    bestCost[nextNode] = nextCost
                    previous[nextNode] = current.nodeId to t
                    queue.add(QueueEntry(nextNode, nextCost))
                }
            }
        }

        if (!bestCost.containsKey(goalId)) return null

        val traversals = ArrayList<Traversal>()
        var cursor = goalId
        var guard = 0
        while (cursor != startId && guard < 10_000) {
            val (prevNode, traversal) = previous[cursor] ?: return null
            traversals.add(traversal)
            cursor = prevNode
            guard++
        }
        traversals.reverse()
        if (traversals.isEmpty()) return null

        var time = 0.0
        traversals.forEach { t -> time += t.edge.lengthMeters / (t.edge.speedKmh / 3.6) }
        return PathResult(traversals, time, bestCost.getValue(goalId))
    }

    private fun buildRouteOption(
        id: String,
        title: String,
        subtitle: String,
        path: PathResult,
        request: RouteRequest,
        originNode: RoadNode,
        destNode: RoadNode,
        evalByEdge: Map<String, ConstraintEvaluation>,
        isSafe: Boolean,
        avoidedHazards: List<AvoidedHazard>,
        violations: List<RouteViolation>,
        summary: String,
        isRecommended: Boolean,
        ignoreSoftTimes: Boolean = false
    ): RouteOption {
        // Yolculuk düğüm dizisi (her kenar için giriş/çıkış düğümleri)
        data class Leg(val edge: RoadEdge, val fromNode: RoadNode, val toNode: RoadNode, val eval: ConstraintEvaluation)

        val legs = path.traversals.map { t ->
            val fromId = if (t.forward) t.edge.from else t.edge.to
            val toId = if (t.forward) t.edge.to else t.edge.from
            Leg(t.edge, DemoNetworkData.nodesById.getValue(fromId), DemoNetworkData.nodesById.getValue(toId), evalByEdge.getValue(t.edge.id))
        }

        val steps = mutableListOf<RouteStep>()
        val polyline = mutableListOf<LatLng>()

        // Başlangıç gerçek konumdan düğüme yaklaşma
        val originApproach = request.origin.distanceMetersTo(originNode.position)
        polyline.add(request.origin)
        if (originApproach > 15.0) {
            val approachDuration = originApproach / (25.0 / 3.6)
            steps.add(
                RouteStep(
                    index = steps.size,
                    maneuver = ManeuverType.DEPART,
                    roadName = "Başlangıç noktası",
                    instruction = "Başlangıç noktasından ${originNode.name} yönüne ilerleyin",
                    distanceMeters = originApproach,
                    durationSeconds = approachDuration,
                    startPoint = request.origin,
                    endPoint = originNode.position,
                    speedLimitKmh = 25,
                    warnings = emptyList()
                )
            )
        }

        var totalDistance = if (originApproach > 15.0) originApproach else 0.0
        var totalDuration = if (originApproach > 15.0) originApproach / (25.0 / 3.6) else 0.0
        var previousBearing: Double? = null

        legs.forEachIndexed { index, leg ->
            val fromPos = leg.fromNode.position
            val toPos = leg.toNode.position
            val bearing = fromPos.bearingTo(toPos)
            val eval = leg.eval
            val softFactor = if (ignoreSoftTimes) 1.0 else eval.softCostFactor
            val effectiveSpeedKmh = (leg.edge.speedKmh / softFactor).coerceAtLeast(15.0)
            val duration = leg.edge.lengthMeters / (effectiveSpeedKmh / 3.6)

            val maneuver: ManeuverType
            val instruction: String
            if (index == 0) {
                maneuver = if (steps.isEmpty()) ManeuverType.DEPART else ManeuverType.STRAIGHT
                instruction = if (steps.isEmpty()) {
                    "Yola çıkın: ${leg.edge.name} üzerinde ilerleyin"
                } else {
                    "${leg.edge.name} üzerinde devam edin"
                }
            } else {
                maneuver = maneuverFromTurn(previousBearing ?: bearing, bearing)
                instruction = instructionFor(maneuver, leg.edge.name)
            }

            val warnings = mutableListOf<String>()
            warnings.addAll(eval.warnings)
            if (leg.eval.allowed) {
                leg.edge.hazardIds.forEach { hazardId ->
                    val hazard = DemoNetworkData.hazardsById[hazardId] ?: return@forEach
                    when (hazard.type) {
                        HazardType.LOW_CLEARANCE -> hazard.maxHeightMeters?.let { limit ->
                            warnings.add(
                                String.format(Locale.US, "Alçak geçit (%.1f m): yavaşlayın ve şerit ortasından geçin", limit)
                            )
                        }
                        HazardType.WEIGHT_LIMIT -> warnings.add("Ağırlık sınırlı köprü: ${hazard.name}")
                        HazardType.BRIDGE -> if (!warnings.any { it.contains("köprü", ignoreCase = true) }) {
                            warnings.add("Köprü geçişi: ${hazard.name}")
                        }
                        else -> Unit
                    }
                }
            }
            if (!leg.eval.allowed) {
                leg.eval.violations.forEach { v -> warnings.add("Kısıtlama ihlali: ${v.title}") }
            }

            val speedLimit = (Math.round(leg.edge.speedKmh / 5.0) * 5).toInt()
            steps.add(
                RouteStep(
                    index = steps.size,
                    maneuver = maneuver,
                    roadName = leg.edge.name,
                    instruction = instruction,
                    distanceMeters = leg.edge.lengthMeters,
                    durationSeconds = duration,
                    startPoint = fromPos,
                    endPoint = toPos,
                    speedLimitKmh = speedLimit,
                    warnings = warnings.distinct()
                )
            )
            if (polyline.last().distanceMetersTo(fromPos) > 1.0) {
                polyline.add(fromPos)
            }
            polyline.add(toPos)
            totalDistance += leg.edge.lengthMeters
            totalDuration += duration
            previousBearing = bearing
        }

        // Hedefe son yaklaşma
        val destApproach = destNode.position.distanceMetersTo(request.destination)
        if (destApproach > 15.0 && polyline.isNotEmpty() && polyline.last().distanceMetersTo(request.destination) > 1.0) {
            val approachDuration = destApproach / (25.0 / 3.6)
            steps.add(
                RouteStep(
                    index = steps.size,
                    maneuver = ManeuverType.STRAIGHT,
                    roadName = "Hedefe yaklaşma",
                    instruction = "${request.destinationName} hedefine son yaklaşmayı tamamlayın",
                    distanceMeters = destApproach,
                    durationSeconds = approachDuration,
                    startPoint = destNode.position,
                    endPoint = request.destination,
                    speedLimitKmh = 25,
                    warnings = emptyList()
                )
            )
            polyline.add(request.destination)
            totalDistance += destApproach
            totalDuration += approachDuration
        }

        steps.add(
            RouteStep(
                index = steps.size,
                maneuver = ManeuverType.ARRIVE,
                roadName = request.destinationName,
                instruction = "Hedefe ulaştınız: ${request.destinationName}",
                distanceMeters = 0.0,
                durationSeconds = 0.0,
                startPoint = request.destination,
                endPoint = request.destination,
                speedLimitKmh = 30,
                warnings = emptyList()
            )
        )

        return RouteOption(
            id = id,
            title = title,
            subtitle = subtitle,
            polyline = polyline,
            steps = steps,
            distanceMeters = totalDistance,
            durationSeconds = totalDuration,
            isSafeForVehicle = isSafe,
            avoidedHazards = avoidedHazards,
            violations = violations,
            summary = summary,
            isRecommended = isRecommended,
            source = RouteSource.DEMO
        )
    }

    private fun maneuverFromTurn(previousBearing: Double, nextBearing: Double): ManeuverType {
        val delta = ((nextBearing - previousBearing + 540.0) % 360.0) - 180.0
        return when {
            abs(delta) < 20.0 -> ManeuverType.STRAIGHT
            delta >= 20.0 && delta < 55.0 -> ManeuverType.SLIGHT_RIGHT
            delta >= 55.0 && delta < 135.0 -> ManeuverType.TURN_RIGHT
            delta >= 135.0 && delta < 170.0 -> ManeuverType.SHARP_RIGHT
            delta >= 170.0 -> ManeuverType.UTURN
            delta <= -20.0 && delta > -55.0 -> ManeuverType.SLIGHT_LEFT
            delta <= -55.0 && delta > -135.0 -> ManeuverType.TURN_LEFT
            delta <= -135.0 && delta > -170.0 -> ManeuverType.SHARP_LEFT
            else -> ManeuverType.UTURN
        }
    }

    private fun instructionFor(maneuver: ManeuverType, roadName: String): String = when (maneuver) {
        ManeuverType.STRAIGHT -> "Düz devam edin: $roadName"
        ManeuverType.SLIGHT_LEFT -> "Hafif sola dönün: $roadName"
        ManeuverType.SLIGHT_RIGHT -> "Hafif sağa dönün: $roadName"
        ManeuverType.TURN_LEFT -> "Sola dönün: $roadName"
        ManeuverType.TURN_RIGHT -> "Sağa dönün: $roadName"
        ManeuverType.SHARP_LEFT -> "Keskin sola dönün: $roadName"
        ManeuverType.SHARP_RIGHT -> "Keskin sağa dönün: $roadName"
        ManeuverType.UTURN -> "U dönüşü yapın: $roadName"
        ManeuverType.ROUNDABOUT -> "Dönel kavşaktan çıkın: $roadName"
        ManeuverType.MERGE -> "Yola katılın: $roadName"
        ManeuverType.DEPART -> "Yola çıkın: $roadName"
        ManeuverType.ARRIVE -> "Hedefe ulaştınız: $roadName"
    }
}
