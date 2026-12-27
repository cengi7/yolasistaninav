package com.yolasistani.nav.data.remote

import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.ManeuverType
import com.yolasistani.nav.domain.model.RouteOption
import com.yolasistani.nav.domain.model.RouteResult
import com.yolasistani.nav.domain.model.RouteSource
import com.yolasistani.nav.domain.model.RouteStep
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import com.yolasistani.nav.domain.repository.RouteRequest
import com.yolasistani.nav.domain.repository.RoutingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Gerçek Valhalla rota motoru istemcisi.
 *
 * Araç ölçüleri (gabari, ağırlık, dingil yükü, uzunluk, genişlik, tehlikeli madde)
 * Valhalla "truck" costing seçenekleri olarak gönderilir; Valhalla, OSM üzerindeki
 * maxheight / maxweight / maxwidth / maxlength etiketlerine göre güvenli rotayı hesaplar.
 * Sunucu erişilemezse veya hata dönerse boş sonuç + açıklayıcı mesaj döndürülür
 * (çağıran katman demo motora geri döner).
 */
class ValhallaRoutingRepository : RoutingRepository {

    override suspend fun calculateRoutes(request: RouteRequest): RouteResult = withContext(Dispatchers.IO) {
        try {
            val body = buildRequestBody(request)
            val headers = if (ApiConfig.VALHALLA_API_KEY.isNotBlank()) {
                mapOf("X-API-Key" to ApiConfig.VALHALLA_API_KEY)
            } else {
                emptyMap()
            }
            val response = HttpClient.postJson(
                url = "${ApiConfig.VALHALLA_BASE_URL.trimEnd('/')}/route",
                jsonBody = body,
                headers = headers
            )
            if (response.code !in 200..299) {
                val detail = runCatching {
                    val obj = JSONObject(response.body)
                    "${obj.optString("error")} ${obj.optString("error_code")}".trim()
                }.getOrNull().orEmpty().ifBlank { "HTTP ${response.code}" }
                return@withContext RouteResult(
                    options = emptyList(),
                    recommendedId = null,
                    notice = "Valhalla rota servisi hata döndürdü: $detail",
                    source = RouteSource.VALHALLA
                )
            }
            parseResponse(response.body, request)
        } catch (e: Exception) {
            RouteResult(
                options = emptyList(),
                recommendedId = null,
                notice = "Canlı rota servisine ulaşılamadı: ${e.message ?: "bilinmeyen hata"}",
                source = RouteSource.VALHALLA
            )
        }
    }

    private fun buildRequestBody(request: RouteRequest): String {
        val profile = request.profile
        val costing = when (profile.type) {
            VehicleType.CAR -> "auto"
            VehicleType.MOTORCYCLE -> "motorcycle"
            VehicleType.MINIBUS, VehicleType.TRUCK -> "truck"
        }

        val costingOptions = JSONObject()
        when (profile.type) {
            VehicleType.CAR, VehicleType.MOTORCYCLE -> {
                costingOptions.put("use_highways", if (profile.preferHighways) 0.9 else 0.5)
                costingOptions.put("use_tolls", if (profile.avoidTolls) 0.0 else 0.5)
            }
            VehicleType.MINIBUS, VehicleType.TRUCK -> {
                costingOptions.put("height", profile.heightMeters)
                costingOptions.put("width", profile.widthMeters)
                costingOptions.put("length", profile.lengthMeters)
                costingOptions.put("weight", profile.totalWeightTons)
                costingOptions.put("axle_load", profile.axleWeightTons)
                costingOptions.put("hazmat", profile.hazmat)
                costingOptions.put("use_highways", if (profile.preferHighways) 0.9 else 0.5)
                costingOptions.put("use_tolls", if (profile.avoidTolls) 0.0 else 0.5)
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
            .toString()
    }

    internal fun parseResponse(body: String, request: RouteRequest): RouteResult {
        val root = JSONObject(body)
        if (root.has("error")) {
            return RouteResult(
                options = emptyList(),
                recommendedId = null,
                notice = "Valhalla: ${root.optString("error")} (${root.optString("error_code")})",
                source = RouteSource.VALHALLA
            )
        }

        val options = mutableListOf<RouteOption>()

        val primaryTrip = root.optJSONObject("trip")
        if (primaryTrip != null) {
            options.add(parseTrip(primaryTrip, request, id = "valhalla_primary", index = 0, isPrimary = true))
        }

        val alternates = root.optJSONArray("alternates")
        if (alternates != null) {
            for (i in 0 until alternates.length()) {
                val alt = alternates.optJSONObject(i) ?: continue
                val trip = alt.optJSONObject("trip") ?: continue
                options.add(parseTrip(trip, request, id = "valhalla_alt_$i", index = i + 1, isPrimary = false))
            }
        }

        if (options.isEmpty()) {
            return RouteResult(
                options = emptyList(),
                recommendedId = null,
                notice = "Valhalla servisi rota döndürmedi.",
                source = RouteSource.VALHALLA
            )
        }

        return RouteResult(
            options = options,
            recommendedId = options.first().id,
            notice = null,
            source = RouteSource.VALHALLA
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
            "Aracınız İçin En Güvenli Rota (Valhalla)"
        } else {
            "Alternatif Rota $index (Valhalla)"
        }

        return RouteOption(
            id = id,
            title = title,
            subtitle = "Valhalla / OpenStreetMap • araç ölçülerinize göre hesaplandı",
            polyline = polyline,
            steps = steps,
            distanceMeters = totalDistance,
            durationSeconds = totalDuration,
            isSafeForVehicle = true,
            summary = "",
            isRecommended = isPrimary,
            source = RouteSource.VALHALLA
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
}

/** Google/Valhalla "encoded polyline" biçimini çözer (varsayılan hassasiyet 6). */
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
