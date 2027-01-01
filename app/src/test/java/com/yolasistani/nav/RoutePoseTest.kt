package com.yolasistani.nav

import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.polylineLengthMeters
import com.yolasistani.nav.domain.model.routePoseAlongPolyline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Rota üzerinde konum + yön hesabının (özellikle U dönüşlerinde) doğrulanması. */
class RoutePoseTest {

    private fun assertHeading(expected: Float, actual: Float, tolerance: Float = 3f) {
        val diff = abs(((actual - expected + 540f) % 360f) - 180f)
        assertTrue("Beklenen yön $expected, bulunan $actual", diff <= tolerance)
    }

    @Test
    fun straightRouteHeadingFollowsSegment() {
        // Ekvator üzerinde kuzeye doğru düz rota (~111 m)
        val line = listOf(LatLng(0.0, 0.0), LatLng(0.001, 0.0))
        val pose = routePoseAlongPolyline(line, 50.0)
        assertHeading(0f, pose.heading)
        assertEquals(0.00045, pose.position.lat, 0.0002)
    }

    @Test
    fun duplicatePointsDoNotBreakHeading() {
        val line = listOf(LatLng(0.0, 0.0), LatLng(0.0, 0.0), LatLng(0.0, 0.001))
        val pose = routePoseAlongPolyline(line, 20.0)
        assertHeading(90f, pose.heading)
    }

    @Test
    fun uturnArrowPointsToReturnDirectionAtTheTurn() {
        // Doğuya ~100 m, kısa kuzey bağlantısı (~11 m), sonra batıya ~100 m (U dönüşü)
        val line = listOf(
            LatLng(0.0, 0.0),
            LatLng(0.0, 0.0009),
            LatLng(0.0001, 0.0009),
            LatLng(0.0001, 0.0)
        )
        val leg1 = line[0].distanceMetersTo(line[1])
        val leg2 = line[1].distanceMetersTo(line[2])

        // Gidiş yönü doğu
        assertHeading(90f, routePoseAlongPolyline(line, leg1 * 0.5).heading)
        // U dönüşünün tamamlandığı noktada (kuzey bağlantının bittiği yer) yön batı olmalı
        assertHeading(270f, routePoseAlongPolyline(line, leg1 + leg2).heading)
        // Dönüş sonrası düz gidişte de batı
        assertHeading(270f, routePoseAlongPolyline(line, leg1 + leg2 + 30.0).heading)
    }

    @Test
    fun headingRotatesBeforeSharpTurnInsteadOfAtIt() {
        // Kuzeye ~100 m, sonra sağa (doğuya) 90° dönüş
        val line = listOf(LatLng(0.0, 0.0), LatLng(0.0009, 0.0), LatLng(0.0009, 0.0009))
        val corner = line[0].distanceMetersTo(line[1])

        // Köşeden 20 m önce hâlâ kuzey
        assertHeading(0f, routePoseAlongPolyline(line, corner - 20.0).heading)
        // Köşeye 3 m kala yön doğuya doğru dönmeye başlamış olmalı (0 < açı < 90)
        val approach = routePoseAlongPolyline(line, corner - 3.0).heading
        assertTrue("Köşeye yaklaşırken yön dönmeliydi: $approach", approach > 10f && approach < 80f)
        // Köşede tam doğu
        assertHeading(90f, routePoseAlongPolyline(line, corner).heading)
        // Köşeden sonra doğu
        assertHeading(90f, routePoseAlongPolyline(line, corner + 25.0).heading)
    }

    @Test
    fun posePositionStaysOnRoute() {
        val line = listOf(LatLng(0.0, 0.0), LatLng(0.0, 0.001), LatLng(0.001, 0.001))
        val total = polylineLengthMeters(line)
        val pose = routePoseAlongPolyline(line, total + 500.0)
        assertEquals(line.last().lat, pose.position.lat, 1e-6)
        assertEquals(line.last().lng, pose.position.lng, 1e-6)
        assertHeading(0f, pose.heading)
    }
}
