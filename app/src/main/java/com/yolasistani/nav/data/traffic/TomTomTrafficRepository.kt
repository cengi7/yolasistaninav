package com.yolasistani.nav.data.traffic

import com.yolasistani.nav.data.remote.ApiConfig
import com.yolasistani.nav.data.remote.HttpClient
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.TrafficLevel
import com.yolasistani.nav.domain.model.TrafficSpan
import com.yolasistani.nav.domain.model.pointAlongPolyline
import com.yolasistani.nav.domain.model.polylineLengthMeters
import com.yolasistani.nav.domain.repository.TrafficRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

/**
 * TomTom Traffic Flow API ile gerçek anlık trafik akışı sağlar.
 *
 * Rota poligonu üzerinde ~600 m'de bir (en fazla 24 nokta) örnek alınır; her örnek için TomTom'dan
 * `currentSpeed` ve `freeFlowSpeed` istenir. Oran (anlık hız / serbest akış hızı):
 *   ≥ 0.80 → yeşil (akıcı), ≥ 0.60 → sarı (hafif), ≥ 0.40 → turuncu (yoğun), altı → kırmızı (ağır).
 * API anahtarı yoksa veya istekler başarısızsa boş liste döner; uygulama **uydurma trafik rengi üretmez**.
 */
class TomTomTrafficRepository(
    private val apiKey: String = ApiConfig.TOMTOM_API_KEY
) : TrafficRepository {

    override val isConfigured: Boolean get() = apiKey.isNotBlank()

    override val sourceName: String = "TomTom"

    override suspend fun getTraffic(polyline: List<LatLng>): List<TrafficSpan> = withContext(Dispatchers.IO) {
        if (!isConfigured || polyline.size < 2) return@withContext emptyList()
        val total = polylineLengthMeters(polyline)
        if (total < 150.0) return@withContext emptyList()

        val sampleDistances = sampleTrafficDistances(polyline)
        // Örnekler en fazla 6'sı aynı anda olacak şekilde paralel istenir (toplam süre ~1-2 saniye)
        val gate = Semaphore(6)
        val levels = coroutineScope {
            sampleDistances.map { distance ->
                async {
                    gate.withPermit {
                        val point = pointAlongPolyline(polyline, distance).first
                        runCatching { fetchLevel(point) }.getOrNull()
                    }
                }
            }.awaitAll()
        }
        buildTrafficSpans(polyline, sampleDistances, levels)
    }

    private fun fetchLevel(point: LatLng): TrafficLevel? {
        val url = String.format(
            Locale.US,
            "%s/traffic/services/4/flowSegmentData/absolute/10/json?key=%s&point=%.6f,%.6f&unit=KMPH",
            ApiConfig.TOMTOM_TRAFFIC_BASE_URL.trimEnd('/'),
            apiKey,
            point.lat,
            point.lng
        )
        val response = HttpClient.get(url, timeoutMs = 6_000)
        if (response.code !in 200..299) return null
        return parseFlowSegmentLevel(response.body)
    }
}

/** TomTom `flowSegmentData` yanıtından trafik seviyesini çıkarır. */
internal fun parseFlowSegmentLevel(body: String): TrafficLevel? {
    val data = runCatching { JSONObject(body).optJSONObject("flowSegmentData") }.getOrNull() ?: return null
    if (data.optBoolean("roadClosure", false)) return TrafficLevel.SEVERE
    val current = data.optDouble("currentSpeed", Double.NaN)
    val freeFlow = data.optDouble("freeFlowSpeed", Double.NaN)
    if (current.isNaN() || freeFlow.isNaN() || freeFlow <= 0.0) return null
    return trafficLevelForRatio(current / freeFlow)
}

/** Anlık hızın serbest akış hızına oranını dört trafik seviyesine eşler. */
internal fun trafficLevelForRatio(ratio: Double): TrafficLevel = when {
    ratio >= 0.80 -> TrafficLevel.FREE_FLOW
    ratio >= 0.60 -> TrafficLevel.LIGHT
    ratio >= 0.40 -> TrafficLevel.HEAVY
    else -> TrafficLevel.SEVERE
}

/**
 * Poligon boyunca örnekleme mesafeleri (metre). Adım en az [minStepMeters], örnek sayısı en fazla
 * [maxSamples] olur; örnekler eşit parçaların ortasına yerleştirilir (rota sonu da kapsanır).
 */
internal fun sampleTrafficDistances(
    polyline: List<LatLng>,
    maxSamples: Int = 24,
    minStepMeters: Double = 600.0
): List<Double> {
    val total = polylineLengthMeters(polyline)
    if (total <= 0.0) return emptyList()
    val step = maxOf(minStepMeters, total / maxSamples)
    val count = kotlin.math.ceil(total / step).toInt().coerceAtLeast(1).coerceAtMost(maxSamples)
    val segment = total / count
    return (0 until count).map { index -> (index + 0.5) * segment }
}

/** [startMeters, endMeters] aralığındaki poligon parçasını (iç köşeleriyle birlikte) döndürür. */
internal fun subPolyline(polyline: List<LatLng>, startMeters: Double, endMeters: Double): List<LatLng> {
    if (polyline.isEmpty() || endMeters <= startMeters) return emptyList()
    val result = ArrayList<LatLng>()
    result.add(pointAlongPolyline(polyline, startMeters).first)
    var cumulative = 0.0
    for (i in 0 until polyline.size - 1) {
        cumulative += polyline[i].distanceMetersTo(polyline[i + 1])
        if (cumulative > startMeters + 0.5 && cumulative < endMeters - 0.5) {
            result.add(polyline[i + 1])
        }
    }
    result.add(pointAlongPolyline(polyline, endMeters).first)
    return result
}

/**
 * Örnek seviyelerini (null = veri yok → mavi kalır) poligon parçalarına dönüştürür;
 * ardışık aynı seviyeli parçalar tek [TrafficSpan]'de birleştirilir.
 */
internal fun buildTrafficSpans(
    polyline: List<LatLng>,
    sampleDistances: List<Double>,
    levels: List<TrafficLevel?>
): List<TrafficSpan> {
    if (sampleDistances.isEmpty() || sampleDistances.size != levels.size) return emptyList()
    val total = polylineLengthMeters(polyline)
    val n = sampleDistances.size
    val boundaries = DoubleArray(n + 1)
    boundaries[0] = 0.0
    for (i in 1 until n) {
        boundaries[i] = ((sampleDistances[i - 1] + sampleDistances[i]) / 2.0).coerceIn(boundaries[i - 1], total)
    }
    boundaries[n] = total

    val spans = mutableListOf<TrafficSpan>()
    for (i in 0 until n) {
        val level = levels[i] ?: continue
        val points = subPolyline(polyline, boundaries[i], boundaries[i + 1])
        if (points.size < 2) continue
        val last = spans.lastOrNull()
        if (last != null && last.level == level && last.points.last().distanceMetersTo(points.first()) < 0.5) {
            spans[spans.lastIndex] = last.copy(points = last.points + points.drop(1))
        } else {
            spans.add(TrafficSpan(points, level))
        }
    }
    return spans
}
