package com.yolasistani.nav

import com.yolasistani.nav.data.traffic.buildTrafficSpans
import com.yolasistani.nav.data.traffic.parseFlowSegmentLevel
import com.yolasistani.nav.data.traffic.sampleTrafficDistances
import com.yolasistani.nav.data.traffic.trafficLevelForRatio
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.TrafficLevel
import com.yolasistani.nav.domain.model.polylineLengthMeters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trafik akış rengi eşlemesi, TomTom yanıt çözümü ve rota parçalama testleri. */
class TrafficTest {

    /** Kuzeye doğru düz bir poligon; yaklaşık [meters] metre uzunluğunda. */
    private fun straightLine(meters: Double): List<LatLng> {
        val segments = 20
        val degreesPerSegment = (meters / segments) / 110_540.0
        return (0..segments).map { i -> LatLng(41.0 + degreesPerSegment * i, 28.95) }
    }

    @Test
    fun ratioMappingUsesFourLevels() {
        assertEquals(TrafficLevel.FREE_FLOW, trafficLevelForRatio(0.95))
        assertEquals(TrafficLevel.FREE_FLOW, trafficLevelForRatio(0.80))
        assertEquals(TrafficLevel.LIGHT, trafficLevelForRatio(0.79))
        assertEquals(TrafficLevel.LIGHT, trafficLevelForRatio(0.60))
        assertEquals(TrafficLevel.HEAVY, trafficLevelForRatio(0.59))
        assertEquals(TrafficLevel.HEAVY, trafficLevelForRatio(0.40))
        assertEquals(TrafficLevel.SEVERE, trafficLevelForRatio(0.39))
        assertEquals(TrafficLevel.SEVERE, trafficLevelForRatio(0.0))
    }

    @Test
    fun parsesTomTomFlowSegment() {
        val free = """{"flowSegmentData":{"currentSpeed":48,"freeFlowSpeed":52,"roadClosure":false}}"""
        assertEquals(TrafficLevel.FREE_FLOW, parseFlowSegmentLevel(free))

        val jam = """{"flowSegmentData":{"currentSpeed":10,"freeFlowSpeed":50}}"""
        assertEquals(TrafficLevel.SEVERE, parseFlowSegmentLevel(jam))

        val closed = """{"flowSegmentData":{"currentSpeed":0,"freeFlowSpeed":50,"roadClosure":true}}"""
        assertEquals(TrafficLevel.SEVERE, parseFlowSegmentLevel(closed))

        assertNull(parseFlowSegmentLevel("""{"flowSegmentData":{"currentSpeed":20,"freeFlowSpeed":0}}"""))
        assertNull(parseFlowSegmentLevel("""{"error":"Unauthorized"}"""))
        assertNull(parseFlowSegmentLevel("gecersiz"))
    }

    @Test
    fun samplingRespectsLimits() {
        assertEquals(2, sampleTrafficDistances(straightLine(900.0)).size)
        assertEquals(4, sampleTrafficDistances(straightLine(2_100.0)).size)
        assertEquals(24, sampleTrafficDistances(straightLine(20_000.0)).size)

        val long = sampleTrafficDistances(straightLine(40_000.0))
        assertEquals(24, long.size)
        assertTrue(long.zipWithNext().all { (a, b) -> b > a })
        val total = polylineLengthMeters(straightLine(40_000.0))
        assertTrue(long.all { it in 0.0..total })
    }

    @Test
    fun spansMergeAdjacentSameLevelsAndSkipMissing() {
        val polyline = straightLine(4000.0)
        val total = polylineLengthMeters(polyline)
        val distances = listOf(0.125, 0.375, 0.625, 0.875).map { it * total }

        val levels = listOf(TrafficLevel.FREE_FLOW, TrafficLevel.LIGHT, TrafficLevel.LIGHT, TrafficLevel.SEVERE)
        val spans = buildTrafficSpans(polyline, distances, levels)
        assertEquals(3, spans.size)
        assertEquals(TrafficLevel.FREE_FLOW, spans[0].level)
        assertEquals(TrafficLevel.LIGHT, spans[1].level)
        assertEquals(TrafficLevel.SEVERE, spans[2].level)
        assertTrue(spans.all { it.points.size >= 2 })
        // Birleşen "hafif" parça poligonun ortasındaki ~2 km'yi kapsar
        assertEquals(2000.0, polylineLengthMeters(spans[1].points), 60.0)

        // Veri olmayan (null) örnek atlanır: iki ayrı yoğun parça kalır
        val withGap = buildTrafficSpans(polyline, distances, listOf(TrafficLevel.HEAVY, null, TrafficLevel.HEAVY, null))
        assertEquals(2, withGap.size)
    }
}
