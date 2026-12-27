package com.yolasistani.nav

import com.yolasistani.nav.data.hazards.OverpassHazardRepository
import com.yolasistani.nav.data.remote.PolylineDecoder
import com.yolasistani.nav.data.remote.ValhallaRoutingRepository
import com.yolasistani.nav.domain.model.HazardType
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.ManeuverType
import com.yolasistani.nav.domain.model.RouteSource
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import com.yolasistani.nav.domain.repository.RouteRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Valhalla ve Overpass yanıt çözümleyicilerinin gerçek yanıt yapısıyla doğrulanması. */
class OnlineParsingTest {

    private val request = RouteRequest(
        origin = LatLng(41.037, 28.985),
        destination = LatLng(41.0395, 28.894),
        originName = "Taksim Meydanı",
        destinationName = "Büyük İstanbul Otogarı",
        profile = VehicleProfile.defaultFor(VehicleType.TRUCK)
    )

    @Test
    fun decodesPolyline6() {
        // Valhalla 'encoded polyline6' örneği: (38.5, -120.2), (40.7, -120.95), (43.252, -126.453)
        val points = PolylineDecoder.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", precision = 5)
        assertEquals(3, points.size)
        assertEquals(38.5, points[0].lat, 1e-5)
        assertEquals(-120.2, points[0].lng, 1e-5)
        assertEquals(40.7, points[1].lat, 1e-5)
        assertEquals(43.252, points[2].lat, 1e-5)
        assertEquals(-126.453, points[2].lng, 1e-5)

        assertTrue(PolylineDecoder.decode("", 6).isEmpty())

        // Valhalla'nın kullandığı 6 haneli hassasiyetle kodlanmış İstanbul örneği
        // (41.0370, 28.9850) → (41.0300, 28.9700) → (41.0235, 28.9500) → (41.0395, 28.8940)
        val six = PolylineDecoder.decode("okugmAoibhv@ntLnh\\fuK~`f@_g^~jlB", precision = 6)
        assertEquals(4, six.size)
        assertEquals(41.037, six[0].lat, 1e-5)
        assertEquals(28.985, six[0].lng, 1e-5)
        assertEquals(41.0395, six[3].lat, 1e-5)
        assertEquals(28.894, six[3].lng, 1e-5)
    }

    @Test
    fun parsesValhallaTruckResponse() {
        val stream = javaClass.classLoader!!.getResourceAsStream("valhalla_truck_sample.json")
        assertNotNull("valhalla_truck_sample.json test kaynağı bulunamadı", stream)
        val body = stream!!.bufferedReader(Charsets.UTF_8).use { it.readText() }

        val result = ValhallaRoutingRepository().parseResponse(body, request)

        assertEquals(RouteSource.VALHALLA, result.source)
        assertEquals(2, result.options.size) // birincil rota + 1 alternatif
        assertEquals("valhalla_primary", result.recommendedId)

        val primary = result.options[0]
        assertTrue(primary.isRecommended)
        assertTrue(primary.isSafeForVehicle)
        assertEquals("valhalla_primary", primary.id)
        assertTrue("Rota mesafesi km'den metreye çevrilmeli", primary.distanceMeters in 15_000.0..16_000.0)
        assertTrue("Rota süresi saniye cinsinden olmalı", primary.durationSeconds in 2000.0..2400.0)
        assertTrue("Poligon çok sayıda nokta içermeli", primary.polyline.size > 50)
        assertEquals(4, primary.steps.size)

        val first = primary.steps[0]
        assertEquals(ManeuverType.DEPART, first.maneuver)
        assertTrue(first.instruction.contains("Caddesi") || first.instruction.contains("yönüne"))
        assertTrue(first.roadName.isNotBlank())
        assertTrue(first.speedLimitKmh in 15..120)
        assertTrue(first.startPoint.lat in 40.9..41.2)
        assertTrue(first.startPoint.lng in 28.6..29.1)
        // verbal_multi_cue boolean'ı uyarı olarak eklenmemeli
        assertFalse(first.warnings.any { it == "true" || it == "false" })

        val second = primary.steps[1]
        assertTrue(second.maneuver in setOf(ManeuverType.TURN_LEFT, ManeuverType.TURN_RIGHT, ManeuverType.SLIGHT_LEFT, ManeuverType.SLIGHT_RIGHT))
        assertTrue(second.distanceMeters > 0.0)

        val alternate = result.options[1]
        assertEquals("valhalla_alt_0", alternate.id)
        assertFalse(alternate.isRecommended)
        assertEquals(3, alternate.steps.size)
        assertTrue(alternate.polyline.isNotEmpty())
    }

    @Test
    fun parsesOverpassElements() {
        val body = """
            {
              "elements": [
                {"type": "node", "id": 579904676, "lat": 41.0412, "lon": 28.9495,
                 "tags": {"barrier": "height_restrictor", "maxheight": "3.4", "name": "Test Alt Geçidi"}},
                {"type": "way", "id": 123456, "center": {"lat": 41.0301, "lon": 28.9555},
                 "tags": {"maxweight": "12 t", "name": "Test Köprüsü"}},
                {"type": "way", "id": 654321, "center": {"lat": 41.0288, "lon": 28.9470},
                 "tags": {"surface": "cobblestone", "smoothness": "bad", "name": "Test Sokak"}},
                {"type": "node", "id": 269508057, "lat": 41.0, "lon": 28.9,
                 "tags": {"maxheight": "default", "railway": "level_crossing"}},
                {"type": "node", "id": 999, "lat": 41.01, "lon": 28.91,
                 "tags": {"maxwidth": "2.2", "maxlength": "8", "name": "Test Darlık"}}
              ]
            }
        """.trimIndent()

        val hazards = OverpassHazardRepository().parseElements(body)

        val clearance = hazards.firstOrNull { it.id == "osm_node_579904676_height" }
        assertNotNull("maxheight düğümü LOW_CLEARANCE olarak çözülmeli", clearance)
        assertEquals(HazardType.LOW_CLEARANCE, clearance!!.type)
        assertEquals(3.4, clearance.maxHeightMeters!!, 1e-6)
        assertEquals(2, clearance.severity)
        assertEquals(LatLng(41.0412, 28.9495), clearance.position)

        val weight = hazards.firstOrNull { it.id == "osm_way_123456_weight" }
        assertNotNull("maxweight '12 t' 12 tona çevrilmeli", weight)
        assertEquals(12.0, weight!!.maxWeightTons!!, 1e-6)
        assertEquals(LatLng(41.0301, 28.9555), weight.position)

        val surface = hazards.firstOrNull { it.id == "osm_way_654321_surface" }
        assertNotNull("cobblestone/bad LOW_GROUND olarak çözülmeli", surface)
        assertEquals(HazardType.LOW_GROUND, surface!!.type)
        assertEquals(1, surface.severity)

        // maxheight=default olan hemzemin geçit tehlike olarak eklenmemeli
        assertTrue(hazards.none { it.id.startsWith("osm_node_269508057") })

        val width = hazards.firstOrNull { it.id == "osm_node_999_width" }
        val length = hazards.firstOrNull { it.id == "osm_node_999_length" }
        assertEquals(2.2, width!!.maxWidthMeters!!, 1e-6)
        assertEquals(8.0, length!!.maxLengthMeters!!, 1e-6)
    }

    @Test
    fun alternativeExcludePointsFollowPrimaryPolyline() {
        val repo = ValhallaRoutingRepository()
        // Doğu-batı doğrultusunda ~4,4 km düz bir poligon (0.001° enlem ≈ 111 m)
        val polyline = (0..40).map { i -> LatLng(41.0 + i * 0.001, 28.95) }

        val sets = repo.buildExcludeSets(polyline)
        assertEquals(3, sets.size)
        assertEquals(listOf(1, 2, 3), sets.map { it.size })
        // İlk küme (%50) poligonun orta noktasına, ikinci küme %30 ve %70 noktalarına denk gelmeli
        assertEquals(41.020, sets[0][0].lat, 0.001)
        assertEquals(41.012, sets[1][0].lat, 0.001)
        assertEquals(41.028, sets[1][1].lat, 0.001)

        // Çok kısa poligon için alternatif aranmaz
        assertTrue(repo.buildExcludeSets(listOf(LatLng(41.0, 28.95), LatLng(41.0005, 28.95))).isEmpty())
    }

    @Test
    fun distinctRouteDetectionRejectsCopiesAndAcceptsDifferentPath() {
        val repo = ValhallaRoutingRepository()
        fun option(id: String, latOffset: Double, duration: Double, distance: Double) = com.yolasistani.nav.domain.model.RouteOption(
            id = id,
            title = id,
            subtitle = "",
            polyline = (0..20).map { i -> LatLng(41.0 + i * 0.001 + latOffset, 28.95) },
            steps = emptyList(),
            distanceMeters = distance,
            durationSeconds = duration,
            isSafeForVehicle = true
        )
        val primary = option("primary", 0.0, 1200.0, 10_000.0)
        val copy = option("copy", 0.0, 1210.0, 10_050.0)
        val shifted = option("shifted", 0.004, 1250.0, 10_200.0) // ~450 m yana kaymış güzergâh

        assertFalse(repo.isDistinctRoute(copy, listOf(primary)))
        assertTrue(repo.isDistinctRoute(shifted, listOf(primary)))
    }
}
