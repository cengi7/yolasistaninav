package com.yolasistani.nav.data.remote

import android.util.Log
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.ManeuverType
import com.yolasistani.nav.domain.model.RouteOption
import com.yolasistani.nav.domain.model.RouteResult
import com.yolasistani.nav.domain.model.RouteSource
import com.yolasistani.nav.domain.model.RouteStep
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import com.yolasistani.nav.domain.model.pointAlongPolyline
import com.yolasistani.nav.domain.model.polylineLengthMeters
import com.yolasistani.nav.domain.repository.RouteRequest
import com.yolasistani.nav.domain.repository.RoutingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Açık kaynak, OpenStreetMap tabanlı canlı rota servisi istemcisi.
 *
 * Birincil servis Valhalla'dır (araç ölçüleri — gabari, ağırlık, dingil yükü, uzunluk, genişlik,
 * tehlikeli madde — "truck" maliyet seçenekleri olarak gönderilir; servis OSM'deki maxheight /
 * maxweight / maxwidth / maxlength etiketlerine göre güvenli rotayı hesaplar).
 *
 * Dayanıklılık: birden fazla Valhalla sunucusu sırayla denenir; hepsi başarısız olursa yolda
 * kalınmaması için otomobil ve motosiklet profillerinde OSRM yedek sunucuları devreye girer.
 * Tüm sunucular başarısız olursa kullanıcıya teknik hata ayrıntısı yerine anlaşılır bir Türkçe mesaj döner.
 */
class LiveRoutingRepository : RoutingRepository {

    /** Sunucudan 2xx dışı yanıt geldiğinde fırlatılır (teknik ayrıntı yalnızca günlüğe yazılır). */
    private class RouteHttpException(val detail: String) : Exception(detail)

    /** Varsayılan olarak hedeflenen toplam rota seçeneği sayısı (birincil + 2 alternatif). */
    private val targetOptionCount = 3

    override suspend fun calculateRoutes(request: RouteRequest): RouteResult = withContext(Dispatchers.IO) {
        val failures = mutableListOf<String>()

        // 1) Valhalla sunucuları: araç ölçülerine göre güvenli rota
        for (baseUrl in ApiConfig.VALHALLA_BASE_URLS) {
            try {
                val result = calculateViaValhalla(baseUrl, request)
                if (result.options.isNotEmpty()) return@withContext result
                failures.add("$baseUrl: rota döndürmedi")
            } catch (e: Exception) {
                Log.w(TAG, "Valhalla $baseUrl başarısız: ${e.message}")
                failures.add("$baseUrl: ${e.message ?: "hata"}")
            }
        }

        // 2) OSRM yedeği: yalnızca otomobil / motosiklet (bu profillerde gabari/ağırlık kısıtı yoktur).
        // Kamyon ve minibüs için ölçü kısıtları kritik olduğundan yedek servis kullanılmaz.
        if (request.profile.type == VehicleType.CAR || request.profile.type == VehicleType.MOTORCYCLE) {
            for (baseUrl in ApiConfig.OSRM_BASE_URLS) {
                try {
                    val result = calculateViaOsrm(baseUrl, request)
                    if (result.options.isNotEmpty()) {
                        return@withContext result.copy(
                            notice = "Rota yedek servisten alındı. Yol durumunu sürüş sırasında kontrol edin."
                        )
                    }
                    failures.add("$baseUrl: rota döndürmedi")
                } catch (e: Exception) {
                    Log.w(TAG, "OSRM $baseUrl başarısız: ${e.message}")
                    failures.add("$baseUrl: ${e.message ?: "hata"}")
                }
            }
        }

        Log.w(TAG, "Tüm rota sunucuları başarısız: ${failures.joinToString(" | ")}")
        RouteResult(
            options = emptyList(),
            recommendedId = null,
            notice = "Rota servisine şu anda ulaşılamıyor. İnternet bağlantınızı kontrol edip birkaç saniye sonra " +
                "\"Tekrar Dene\"ye basın.",
            source = RouteSource.LIVE
        )
    }

    // ------------------------------------------------------------------
    // Valhalla
    // ------------------------------------------------------------------

    private suspend fun calculateViaValhalla(baseUrl: String, request: RouteRequest): RouteResult {
        val primaryRoot = postValhallaRoute(baseUrl, buildRequestBody(request))
        val parsed = parseResponse(primaryRoot.toString(), request)
        if (parsed.options.isEmpty()) return parsed

        val options = parsed.options.toMutableList()
        if (options.size < targetOptionCount) {
            options.addAll(generateAlternatives(baseUrl, request, options))
        }
        return RouteResult(
            options = options,
            recommendedId = options.first().id,
            notice = parsed.notice,
            source = RouteSource.LIVE
        )
    }

    /**
     * Valhalla çoğu zaman `alternates` alanını kendiliğinden doldurmaz.
     * Bu yüzden birincil rotanın orta noktalarını `exclude_locations` ile hariç tutarak
     * farklı güzergâhlar isteriz; birincil rota ile büyük ölçüde örtüşen (kopya) adayları eleriz.
     */
    private suspend fun generateAlternatives(
        baseUrl: String,
        request: RouteRequest,
        existing: List<RouteOption>
    ): List<RouteOption> {
        val primary = existing.first()
        val excludeSets = buildExcludeSets(primary.polyline)
        if (excludeSets.isEmpty()) return emptyList()
        val needed = targetOptionCount - existing.size

        val responses = coroutineScope {
            excludeSets.take(needed + 1).map { points ->
                async {
                    val body = buildRequestBody(request).apply {
                        put(
                            "exclude_locations",
                            JSONArray().apply {
                                points.forEach { p ->
                                    put(JSONObject().put("lat", p.lat).put("lon", p.lng))
                                }
                            }
                        )
                    }
                    runCatching { postValhallaRoute(baseUrl, body) }.getOrNull()
                }
            }.map { it.await() }
        }

        val result = mutableListOf<RouteOption>()
        val accepted = existing.toMutableList()
        var index = existing.size
        for (root in responses) {
            if (root == null || root.has("error")) continue
            val trip = root.optJSONObject("trip") ?: continue
            val option = runCatching {
                parseTrip(trip, request, id = "live_alt_$index", index = index, isPrimary = false)
            }.getOrNull() ?: continue
            if (!isDistinctRoute(option, accepted)) continue
            result.add(option)
            accepted.add(option)
            index++
            if (result.size >= needed) break
        }
        return result
    }

    private fun postValhallaRoute(baseUrl: String, body: JSONObject): JSONObject {
        val headers = if (ApiConfig.ROUTING_API_KEY.isNotBlank()) {
            mapOf("X-API-Key" to ApiConfig.ROUTING_API_KEY)
        } else {
            emptyMap()
        }
        val response = HttpClient.postJson(
            url = "${baseUrl.trimEnd('/')}/route",
            jsonBody = body.toString(),
            headers = headers,
            timeoutMs = ApiConfig.ROUTE_TIMEOUT_MS
        )
        if (response.code !in 200..299) {
            val detail = runCatching {
                val obj = JSONObject(response.body)
                "${obj.optString("error")} ${obj.optString("error_code")}".trim()
            }.getOrNull().orEmpty().ifBlank { "HTTP ${response.code}" }
            throw RouteHttpException(detail)
        }
        return JSONObject(response.body)
    }

    /**
     * Birincil poligon üzerinden hariç tutulacak nokta kümeleri üretir:
     * [0.50], [0.30, 0.70], [0.20, 0.50, 0.80] — her küme farklı bir alternatif rota dener.
     * Poligon çok kısaysa (alternatif anlamsızsa) boş liste döner.
     */
    internal fun buildExcludeSets(polyline: List<LatLng>): List<List<LatLng>> {
        if (polyline.size < 4) return emptyList()
        val totalLength = polylineLengthMeters(polyline)
        if (totalLength < 800.0) return emptyList()
        val fractionSets = listOf(
            listOf(0.50),
            listOf(0.30, 0.70),
            listOf(0.20, 0.50, 0.80)
        )
        return fractionSets.map { fractions ->
            fractions.mapNotNull { fraction -> pointAlongPolyline(polyline, totalLength * fraction).first }
        }.filter { it.isNotEmpty() }
    }

    /** Aday rota, mevcut rotaların hiçbirinin kopyası değilse true döner. */
    internal fun isDistinctRoute(candidate: RouteOption, existing: List<RouteOption>): Boolean {
        if (candidate.polyline.size < 2 || candidate.distanceMeters <= 0.0) return false
        return existing.none { other -> isSameRoute(candidate, other) }
    }

    /**
     * İki rota "aynı" sayılır: adayın poligon noktalarının en az %85'i diğer rotanın 80 m
     * yakınından geçiyorsa. Böylece yalnızca birkaç sokak farkla aynı güzergâhı tekrar
     * alternatif gibi göstermeyiz; gerçekten farklı (farklı ana arterden giden) rotalar kalır.
     */
    private fun isSameRoute(a: RouteOption, b: RouteOption): Boolean {
        if (a.polyline.size < 2 || b.polyline.size < 2) return false
        return routeOverlapFraction(a.polyline, b.polyline) >= 0.85
    }

    /** [a] poligonunun [b] poligonuna 80 m yakınından geçen örnek noktalarının oranı (0..1). */
    internal fun routeOverlapFraction(a: List<LatLng>, b: List<LatLng>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val aStep = (a.size / 40).coerceAtLeast(1)
        val bStep = (b.size / 300).coerceAtLeast(1)
        val bSamples = b.filterIndexed { index, _ -> index % bStep == 0 }
        if (bSamples.isEmpty()) return 0.0
        var checked = 0
        var matched = 0
        var i = 0
        while (i < a.size) {
            val p = a[i]
            checked++
            var minDistance = Double.MAX_VALUE
            for (q in bSamples) {
                val d = p.distanceMetersTo(q)
                if (d < minDistance) minDistance = d
                if (minDistance < 1.0) break
            }
            if (minDistance <= 80.0) matched++
            i += aStep
        }
        return if (checked == 0) 0.0 else matched.toDouble() / checked
    }

    private fun buildRequestBody(request: RouteRequest): JSONObject {
        val profile = request.profile
        val costing = when (profile.type) {
            VehicleType.CAR -> "auto"
            VehicleType.MOTORCYCLE -> "motorcycle"
            VehicleType.MINIBUS, VehicleType.TRUCK -> "truck"
        }

        val costingOptions = JSONObject()
        when (profile.type) {
            VehicleType.CAR -> {
                // Ana arter/otoyol ağırlığı yüksek, ara sokak ("living street") ağırlığı düşük:
                // Google/Yandex tarzı, alışılmış ana güzergâhlara yakın rotalar üretir.
                costingOptions.put("use_highways", if (profile.preferHighways) 0.9 else 0.8)
                costingOptions.put("use_tolls", if (profile.avoidTolls) 0.0 else 0.5)
                costingOptions.put("use_living_streets", 0.1)
                costingOptions.put("shortest", false)
            }
            VehicleType.MOTORCYCLE -> {
                costingOptions.put("use_highways", if (profile.preferHighways) 0.9 else 0.6)
                costingOptions.put("use_tolls", if (profile.avoidTolls) 0.0 else 0.5)
                costingOptions.put("use_living_streets", 0.2)
                costingOptions.put("shortest", false)
            }
            VehicleType.MINIBUS, VehicleType.TRUCK -> {
                costingOptions.put("height", profile.heightMeters)
                costingOptions.put("width", profile.widthMeters)
                costingOptions.put("length", profile.lengthMeters)
                costingOptions.put("weight", profile.totalWeightTons)
                costingOptions.put("axle_load", profile.axleWeightTons)
                costingOptions.put("hazmat", profile.hazmat)
                costingOptions.put("use_highways", if (profile.preferHighways) 0.9 else 0.7)
                costingOptions.put("use_tolls", if (profile.avoidTolls) 0.0 else 0.5)
                costingOptions.put("use_living_streets", 0.0)
                costingOptions.put("shortest", false)
            }
        }

        val origin = JSONObject()
            .put("lat", request.origin.lat)
            .put("lon", request.origin.lng)
            .put("name", request.originName)
        val destination = JSONObject()
            .put("lat", request.destination.lat)
            .put("lon", request.destination.lng)
            .put("name", request.destinationName)

        return JSONObject()
            .put("locations", JSONArray().put(origin).put(destination))
            .put("costing", costing)
            .put("costing_options", JSONObject().put(costing, costingOptions))
            .put("directions_options", JSONObject().put("units", "kilometers").put("language", "tr-TR"))
            .put("language", "tr-TR")
            .put("units", "kilometers")
            .put("alternates", 2)
    }

    internal fun parseResponse(body: String, request: RouteRequest): RouteResult {
        val root = JSONObject(body)
        if (root.has("error")) {
            return RouteResult(
                options = emptyList(),
                recommendedId = null,
                notice = "Rota servisi: ${root.optString("error")} (${root.optString("error_code")})",
                source = RouteSource.LIVE
            )
        }

        val options = mutableListOf<RouteOption>()

        val primaryTrip = root.optJSONObject("trip")
        if (primaryTrip != null) {
            options.add(parseTrip(primaryTrip, request, id = "live_primary", index = 0, isPrimary = true))
        }

        val alternates = root.optJSONArray("alternates")
        if (alternates != null) {
            for (i in 0 until alternates.length()) {
                val alt = alternates.optJSONObject(i) ?: continue
                val trip = alt.optJSONObject("trip") ?: continue
                options.add(parseTrip(trip, request, id = "live_alt_$i", index = i + 1, isPrimary = false))
            }
        }

        if (options.isEmpty()) {
            return RouteResult(
                options = emptyList(),
                recommendedId = null,
                notice = "Rota servisi rota döndürmedi.",
                source = RouteSource.LIVE
            )
        }

        return RouteResult(
            options = options,
            recommendedId = options.first().id,
            notice = null,
            source = RouteSource.LIVE
        )
    }

    private fun parseTrip(
        trip: JSONObject,
        request: RouteRequest,
        id: String,
        index: Int,
        isPrimary: Boolean
    ): RouteOption {
        val polyline = mutableListOf<LatLng>()
        val steps = mutableListOf<RouteStep>()

        val legs = trip.optJSONArray("legs") ?: JSONArray()
        var totalDistance = 0.0
        var totalDuration = 0.0

        for (legIndex in 0 until legs.length()) {
            val leg = legs.optJSONObject(legIndex) ?: continue
            val legPoints = PolylineDecoder.decode(leg.optString("shape", ""), precision = 6)
            if (legPoints.isNotEmpty()) {
                if (polyline.isNotEmpty() && polyline.last().distanceMetersTo(legPoints.first()) < 1.0) {
                    polyline.addAll(legPoints.drop(1))
                } else {
                    polyline.addAll(legPoints)
                }
            }

            val legSummary = leg.optJSONObject("summary")
            if (legSummary != null && legs.length() == 1) {
                totalDistance = legSummary.optDouble("length", 0.0) * 1000.0
                totalDuration = legSummary.optDouble("time", 0.0)
            }
            // Çok bacaklı rotalarda toplamlar aşağıda adımlardan hesaplanır.

            val maneuvers = leg.optJSONArray("maneuvers") ?: JSONArray()
            for (mIndex in 0 until maneuvers.length()) {
                val m = maneuvers.optJSONObject(mIndex) ?: continue
                val lengthMeters = m.optDouble("length", 0.0) * 1000.0
                val timeSeconds = m.optDouble("time", 0.0)
                val beginIndex = m.optInt("begin_shape_index", 0).coerceIn(0, (legPoints.size - 1).coerceAtLeast(0))
                val endIndex = m.optInt("end_shape_index", beginIndex).coerceIn(0, (legPoints.size - 1).coerceAtLeast(0))
                val startPoint = legPoints.getOrNull(beginIndex) ?: legPoints.firstOrNull() ?: request.origin
                val endPoint = legPoints.getOrNull(endIndex) ?: legPoints.lastOrNull() ?: request.destination

                val rawType = m.optInt("type", 0)
                val maneuver = mapManeuverType(rawType)
                val instruction = m.optString("instruction").ifBlank {
                    m.optString("verbal_post_transition_instruction").ifBlank { "Devam edin" }
                }
                val roadName = streetName(m).ifBlank { roadNameFromInstruction(instruction) }

                val speedLimit = estimateSpeedLimit(m, lengthMeters, timeSeconds)

                steps.add(
                    RouteStep(
                        index = steps.size,
                        maneuver = maneuver,
                        roadName = roadName,
                        instruction = instruction,
                        distanceMeters = lengthMeters,
                        durationSeconds = timeSeconds,
                        startPoint = startPoint,
                        endPoint = endPoint,
                        speedLimitKmh = speedLimit,
                        warnings = emptyList()
                    )
                )
            }
        }

        // Rota özetindeki genel uyarılar (ücretli yol / saat bazlı kısıtlama) ilk adıma eklenir
        val tripWarnings = mutableListOf<String>()
        trip.optJSONObject("summary")?.let { summary ->
            if (summary.optBoolean("has_toll", false)) tripWarnings.add("Ücretli yol içerir")
            if (summary.optBoolean("has_time_restrictions", false)) {
                tripWarnings.add("Bu güzergâhta saat bazlı kısıtlama bulunuyor")
            }
        }
        if (tripWarnings.isNotEmpty() && steps.isNotEmpty()) {
            steps[0] = steps[0].copy(warnings = tripWarnings.distinct())
        }

        // Birden fazla bacak varsa toplamları adımlardan hesapla
        if (legs.length() > 1 || totalDistance <= 0.0) {
            totalDistance = steps.sumOf { it.distanceMeters }
            totalDuration = steps.sumOf { it.durationSeconds }
        }
        if (steps.isEmpty()) {
            steps.add(
                RouteStep(
                    index = 0,
                    maneuver = ManeuverType.DEPART,
                    roadName = request.originName,
                    instruction = "Yola çıkın: ${request.originName}",
                    distanceMeters = totalDistance,
                    durationSeconds = totalDuration,
                    startPoint = polyline.firstOrNull() ?: request.origin,
                    endPoint = polyline.lastOrNull() ?: request.destination,
                    speedLimitKmh = 50,
                    warnings = emptyList()
                )
            )
        }

        val title = if (isPrimary) {
            "Aracınız İçin En Güvenli Rota"
        } else {
            "Alternatif Rota $index"
        }

        return RouteOption(
            id = id,
            title = title,
            subtitle = "OpenStreetMap • araç ölçülerinize göre hesaplandı",
            polyline = polyline,
            steps = steps,
            distanceMeters = totalDistance,
            durationSeconds = totalDuration,
            isSafeForVehicle = true,
            summary = "",
            isRecommended = isPrimary,
            source = RouteSource.LIVE
        )
    }

    private fun streetName(m: JSONObject): String {
        val names = m.optJSONArray("street_names")
        if (names != null && names.length() > 0) {
            val first = names.optString(0)
            if (first.isNotBlank()) return first
        }
        val arrive = m.optString("begin_street_names")
        return arrive.takeIf { it.isNotBlank() }.orEmpty()
    }

    private fun roadNameFromInstruction(instruction: String): String {
        val separators = listOf(" üzerinde ", " boyunca ", ": ")
        separators.forEach { sep ->
            if (instruction.contains(sep)) {
                return instruction.substringAfter(sep).substringBefore(".").trim()
            }
        }
        return instruction.take(40)
    }

    private fun estimateSpeedLimit(m: JSONObject, lengthMeters: Double, timeSeconds: Double): Int {
        val posted = m.optInt("speed", 0)
        if (posted in 10..140) return posted
        return estimateSpeedLimitFrom(lengthMeters, timeSeconds)
    }

    private fun estimateSpeedLimitFrom(lengthMeters: Double, timeSeconds: Double): Int {
        if (lengthMeters > 0.0 && timeSeconds > 0.0) {
            val kmh = (lengthMeters / timeSeconds) * 3.6
            return (kmh / 5.0).roundToInt().coerceIn(15, 120) * 5
        }
        return 50
    }

    private fun mapManeuverType(type: Int): ManeuverType = when (type) {
        1, 2, 3 -> ManeuverType.DEPART
        4, 5, 6 -> ManeuverType.ARRIVE
        7 -> ManeuverType.STRAIGHT
        8 -> ManeuverType.STRAIGHT
        9 -> ManeuverType.SLIGHT_RIGHT
        10 -> ManeuverType.TURN_RIGHT
        11 -> ManeuverType.SHARP_RIGHT
        12, 13 -> ManeuverType.UTURN
        14 -> ManeuverType.SHARP_LEFT
        15 -> ManeuverType.TURN_LEFT
        16 -> ManeuverType.SLIGHT_LEFT
        17 -> ManeuverType.STRAIGHT
        18, 20 -> ManeuverType.TURN_RIGHT
        19, 21 -> ManeuverType.TURN_LEFT
        22 -> ManeuverType.STRAIGHT
        23 -> ManeuverType.SLIGHT_RIGHT
        24 -> ManeuverType.SLIGHT_LEFT
        25 -> ManeuverType.MERGE
        26, 27 -> ManeuverType.ROUNDABOUT
        else -> ManeuverType.STRAIGHT
    }

    // ------------------------------------------------------------------
    // OSRM yedeği (otomobil / motosiklet)
    // ------------------------------------------------------------------

    private fun calculateViaOsrm(baseUrl: String, request: RouteRequest): RouteResult {
        val coords = String.format(
            Locale.US,
            "%.6f,%.6f;%.6f,%.6f",
            request.origin.lng, request.origin.lat,
            request.destination.lng, request.destination.lat
        )
        val url = "${baseUrl.trimEnd('/')}/route/v1/driving/$coords" +
            "?overview=full&geometries=polyline6&steps=true&alternatives=true"
        val response = HttpClient.get(url = url, timeoutMs = ApiConfig.ROUTE_TIMEOUT_MS)
        if (response.code !in 200..299) throw RouteHttpException("HTTP ${response.code}")
        val root = JSONObject(response.body)
        if (root.optString("code") != "Ok") {
            throw RouteHttpException(root.optString("code").ifBlank { "OSRM hatası" })
        }
        val routes = root.optJSONArray("routes")
            ?: return RouteResult(emptyList(), null, null, RouteSource.LIVE)
        val options = mutableListOf<RouteOption>()
        for (i in 0 until routes.length()) {
            val route = routes.optJSONObject(i) ?: continue
            val id = if (i == 0) "live_primary" else "live_alt_${i - 1}"
            val option = runCatching {
                parseOsrmRoute(route, request, id = id, index = i, isPrimary = i == 0)
            }.getOrNull() ?: continue
            if (option.polyline.size < 2 || option.distanceMeters <= 0.0) continue
            if (!isDistinctRoute(option, options)) continue
            options.add(option)
            if (options.size >= targetOptionCount) break
        }
        if (options.isEmpty()) {
            return RouteResult(emptyList(), null, null, RouteSource.LIVE)
        }
        return RouteResult(
            options = options,
            recommendedId = options.first().id,
            notice = null,
            source = RouteSource.LIVE
        )
    }

    private fun parseOsrmRoute(
        route: JSONObject,
        request: RouteRequest,
        id: String,
        index: Int,
        isPrimary: Boolean
    ): RouteOption {
        val polyline = PolylineDecoder.decode(route.optString("geometry"), precision = 6)
        val steps = mutableListOf<RouteStep>()
        val legs = route.optJSONArray("legs") ?: JSONArray()
        for (legIndex in 0 until legs.length()) {
            val leg = legs.optJSONObject(legIndex) ?: continue
            val legSteps = leg.optJSONArray("steps") ?: JSONArray()
            for (sIndex in 0 until legSteps.length()) {
                val s = legSteps.optJSONObject(sIndex) ?: continue
                val maneuver = s.optJSONObject("maneuver") ?: JSONObject()
                val type = maneuver.optString("type")
                val modifier = maneuver.optString("modifier")
                val name = s.optString("name").trim()
                val distance = s.optDouble("distance", 0.0)
                val duration = s.optDouble("duration", 0.0)
                val startPoint = osrmPoint(maneuver.optJSONArray("location"))
                    ?: polyline.firstOrNull() ?: request.origin
                val nextManeuver = legSteps.optJSONObject(sIndex + 1)?.optJSONObject("maneuver")
                val endPoint = osrmPoint(nextManeuver?.optJSONArray("location"))
                    ?: polyline.lastOrNull() ?: request.destination

                steps.add(
                    RouteStep(
                        index = steps.size,
                        maneuver = mapOsrmManeuver(type, modifier),
                        roadName = if (type.equals("arrive", ignoreCase = true)) {
                            request.destinationName
                        } else {
                            name.ifBlank { request.originName }
                        },
                        instruction = osrmInstruction(type, modifier, name, request.destinationName),
                        distanceMeters = distance,
                        durationSeconds = duration,
                        startPoint = startPoint,
                        endPoint = endPoint,
                        speedLimitKmh = estimateSpeedLimitFrom(distance, duration),
                        warnings = emptyList()
                    )
                )
            }
        }
        var totalDistance = route.optDouble("distance", 0.0)
        var totalDuration = route.optDouble("duration", 0.0)
        if (totalDistance <= 0.0) totalDistance = steps.sumOf { it.distanceMeters }
        if (totalDuration <= 0.0) totalDuration = steps.sumOf { it.durationSeconds }
        if (steps.isEmpty()) {
            steps.add(
                RouteStep(
                    index = 0,
                    maneuver = ManeuverType.DEPART,
                    roadName = request.originName,
                    instruction = "Yola çıkın: ${request.originName}",
                    distanceMeters = totalDistance,
                    durationSeconds = totalDuration,
                    startPoint = polyline.firstOrNull() ?: request.origin,
                    endPoint = polyline.lastOrNull() ?: request.destination,
                    speedLimitKmh = 50,
                    warnings = emptyList()
                )
            )
        }
        val title = if (isPrimary) "Aracınız İçin En Güvenli Rota" else "Alternatif Rota $index"
        return RouteOption(
            id = id,
            title = title,
            subtitle = "OpenStreetMap • yedek rota servisi",
            polyline = polyline,
            steps = steps,
            distanceMeters = totalDistance,
            durationSeconds = totalDuration,
            isSafeForVehicle = true,
            summary = "",
            isRecommended = isPrimary,
            source = RouteSource.LIVE
        )
    }

    private fun osrmPoint(location: JSONArray?): LatLng? {
        if (location == null || location.length() < 2) return null
        // OSRM konum dizisi [boylam, enlem] sırasındadır
        val lng = location.optDouble(0, Double.NaN)
        val lat = location.optDouble(1, Double.NaN)
        if (lat.isNaN() || lng.isNaN()) return null
        return LatLng(lat, lng)
    }

    private fun mapOsrmManeuver(type: String, modifier: String): ManeuverType {
        val m = modifier.lowercase(Locale.US)
        return when (type.lowercase(Locale.US)) {
            "depart" -> ManeuverType.DEPART
            "arrive" -> ManeuverType.ARRIVE
            "merge", "on ramp" -> ManeuverType.MERGE
            "roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary" -> ManeuverType.ROUNDABOUT
            "fork" -> when (m) {
                "left", "slight left" -> ManeuverType.SLIGHT_LEFT
                "right", "slight right" -> ManeuverType.SLIGHT_RIGHT
                "sharp left" -> ManeuverType.SHARP_LEFT
                "sharp right" -> ManeuverType.SHARP_RIGHT
                else -> ManeuverType.STRAIGHT
            }
            else -> when (m) {
                "left" -> ManeuverType.TURN_LEFT
                "right" -> ManeuverType.TURN_RIGHT
                "sharp left" -> ManeuverType.SHARP_LEFT
                "sharp right" -> ManeuverType.SHARP_RIGHT
                "slight left" -> ManeuverType.SLIGHT_LEFT
                "slight right" -> ManeuverType.SLIGHT_RIGHT
                "uturn" -> ManeuverType.UTURN
                else -> ManeuverType.STRAIGHT
            }
        }
    }

    private fun osrmInstruction(type: String, modifier: String, roadName: String, destinationName: String): String {
        val m = modifier.lowercase(Locale.US)
        val road = if (roadName.isBlank()) "" else " ($roadName)"
        return when (type.lowercase(Locale.US)) {
            "depart" -> if (roadName.isBlank()) "Yola çıkın" else "Yola çıkın: $roadName"
            "arrive" -> if (destinationName.isBlank()) "Hedefe ulaştınız" else "$destinationName hedefine ulaştınız"
            "roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary" -> "Dönel kavşağa girip devam edin$road"
            "merge" -> "Yola katılın$road"
            "on ramp" -> "Otoyol bağlantısına girin$road"
            "off ramp" -> "Otoyoldan çıkın$road"
            "fork" -> when (m) {
                "left", "slight left", "sharp left" -> "Sola ayrılın$road"
                "right", "slight right", "sharp right" -> "Sağa ayrılın$road"
                else -> "Yol ayrımından devam edin$road"
            }
            "end of road" -> when {
                m.startsWith("left") -> "Yol sonunda sola dönün$road"
                m.startsWith("right") -> "Yol sonunda sağa dönün$road"
                else -> "Yol sonunda devam edin$road"
            }
            "new name", "continue", "use lane" -> when (m) {
                "uturn" -> "U dönüşü yapın$road"
                "left" -> "Sola dönün$road"
                "right" -> "Sağa dönün$road"
                "slight left" -> "Hafif sola dönün$road"
                "slight right" -> "Hafif sağa dönün$road"
                "sharp left" -> "Keskin sola dönün$road"
                "sharp right" -> "Keskin sağa dönün$road"
                else -> "Devam edin$road"
            }
            "turn" -> when (m) {
                "left" -> "Sola dönün$road"
                "right" -> "Sağa dönün$road"
                "slight left" -> "Hafif sola dönün$road"
                "slight right" -> "Hafif sağa dönün$road"
                "sharp left" -> "Keskin sola dönün$road"
                "sharp right" -> "Keskin sağa dönün$road"
                "uturn" -> "U dönüşü yapın$road"
                else -> "Düz devam edin$road"
            }
            else -> "Devam edin$road"
        }
    }

    private companion object {
        const val TAG = "LiveRouting"
    }
}

/** Google/OpenStreetMap "encoded polyline" biçimini çözer (varsayılan hassasiyet 6). */
object PolylineDecoder {

    fun decode(encoded: String, precision: Int = 6): List<LatLng> {
        val result = mutableListOf<LatLng>()
        if (encoded.isEmpty()) return result
        val factor = Math.pow(10.0, precision.toDouble())
        var index = 0
        var lat = 0
        var lng = 0
        val len = encoded.length

        while (index < len) {
            var shift = 0
            var resultValue = 0
            var b: Int
            do {
                if (index >= len) return result
                b = encoded[index++].code - 63
                resultValue = resultValue or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dLat = if ((resultValue and 1) != 0) (resultValue shr 1).inv() else (resultValue shr 1)
            lat += dLat

            shift = 0
            resultValue = 0
            do {
                if (index >= len) return result
                b = encoded[index++].code - 63
                resultValue = resultValue or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dLng = if ((resultValue and 1) != 0) (resultValue shr 1).inv() else (resultValue shr 1)
            lng += dLng

            result.add(LatLng(lat / factor, lng / factor))
        }
        return result
    }
}
