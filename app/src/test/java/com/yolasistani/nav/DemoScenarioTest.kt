package com.yolasistani.nav

import com.yolasistani.nav.data.demo.DemoNetworkData
import com.yolasistani.nav.data.routing.DemoRoutingRepository
import com.yolasistani.nav.domain.engine.ConstraintAvoidanceEngine
import com.yolasistani.nav.domain.model.HazardType
import com.yolasistani.nav.domain.model.ManeuverType
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import com.yolasistani.nav.domain.model.summarizeAvoidedHazards
import com.yolasistani.nav.domain.repository.RouteRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Dört araç tipi için Taksim → Büyük İstanbul Otogarı demo senaryosunun doğrulanması. */
class DemoScenarioTest {

    private val engine = ConstraintAvoidanceEngine()
    private val routing = DemoRoutingRepository(engine)

    private fun requestFor(profile: VehicleProfile, hour: Int = 12) = RouteRequest(
        origin = DemoNetworkData.defaultOrigin.position,
        destination = DemoNetworkData.defaultDestination.position,
        originName = DemoNetworkData.defaultOrigin.name,
        destinationName = DemoNetworkData.defaultDestination.name,
        profile = profile,
        hourOfDay = hour,
        originNodeId = DemoNetworkData.DEFAULT_ORIGIN_NODE_ID,
        destinationNodeId = DemoNetworkData.DEFAULT_DESTINATION_NODE_ID
    )

    @Test
    fun allVehicleTypesGetValidSafeRoutes() {
        VehicleType.values().forEach { type ->
            val profile = VehicleProfile.defaultFor(type)
            val result = routing.compute(requestFor(profile))

            println("=== ${type.label}: ${result.options.size} rota, elenen kenar: ${result.eliminatedEdgeCount}")
            result.options.forEach { option ->
                println(
                    "  - ${option.id} | ${option.title} | %.1f km | %.0f dk | güvenli=%s | ihlal=%d | kaçınılan=%s".format(
                        java.util.Locale.US,
                        option.distanceMeters / 1000.0,
                        option.durationSeconds / 60.0,
                        option.isSafeForVehicle,
                        option.violations.size,
                        summarizeAvoidedHazards(option.avoidedHazards)
                    )
                )
            }
            if (result.notice != null) println("  NOT: ${result.notice}")

            val safe = result.options.first { it.id == "safe" }
            assertTrue("${type.label}: güvenli rota işaretli olmalı", safe.isSafeForVehicle)
            assertTrue("${type.label}: güvenli rota önerilen olmalı", safe.isRecommended)
            assertEquals(result.recommendedId, safe.id)
            assertTrue("${type.label}: poligon en az 2 nokta içermeli", safe.polyline.size >= 2)
            assertTrue("${type.label}: mesafe pozitif olmalı", safe.distanceMeters > 1000.0)
            assertTrue("${type.label}: süre pozitif olmalı", safe.durationSeconds > 60.0)
            assertEquals(ManeuverType.DEPART, safe.steps.first().maneuver)
            assertEquals(ManeuverType.ARRIVE, safe.steps.last().maneuver)
            assertEquals(0.0, safe.steps.last().distanceMeters, 0.001)
            val stepSum = safe.steps.sumOf { it.distanceMeters }
            assertTrue(
                "${type.label}: adım mesafeleri toplamı rota mesafesine eşit olmalı",
                abs(stepSum - safe.distanceMeters) < 1.0
            )
            // Adımların başlangıç noktası rota başlangıcı, bitişi rota hedefi olmalı
            assertEquals(DemoNetworkData.defaultOrigin.position.lat, safe.steps.first().startPoint.lat, 1e-6)
            assertEquals(DemoNetworkData.defaultOrigin.position.lng, safe.steps.first().startPoint.lng, 1e-6)
            assertEquals(DemoNetworkData.defaultDestination.position.lat, safe.steps.last().endPoint.lat, 1e-6)
            assertEquals(DemoNetworkData.defaultDestination.position.lng, safe.steps.last().endPoint.lng, 1e-6)
            // Güvenli rotada ihlal bulunmamalı
            assertTrue("${type.label}: güvenli rotada ihlal olmamalı", safe.violations.isEmpty())
        }
    }

    @Test
    fun truckSafeRouteNeverUsesLowUnderpassOrWeightLimitedBridge() {
        val truck = VehicleProfile.defaultFor(VehicleType.TRUCK)
        val result = routing.compute(requestFor(truck))
        val safe = result.options.first { it.id == "safe" }
        val roadNames = safe.steps.map { it.roadName }

        assertFalse(roadNames.any { it.contains("Unkapanı Alt Geçidi") })
        assertFalse(roadNames.any { it.contains("Mecidiyeköy Alt Geçidi") })
        assertFalse(roadNames.any { it.contains("Haliç Köprüsü") })
        assertFalse(roadNames.any { it.contains("Balat") })
        assertTrue(safe.avoidedHazards.any { it.hazard.id == "h_unkapani" })
        assertNotNull(result.notice)
        assertTrue(result.notice!!.contains("güvenli rota", ignoreCase = true))
    }

    @Test
    fun lowChassisCarAvoidsSpeedBumpUnderpass() {
        val car = VehicleProfile.defaultFor(VehicleType.CAR)
        val result = routing.compute(requestFor(car))
        val safe = result.options.first { it.id == "safe" }
        assertTrue(safe.avoidedHazards.any { it.hazard.type == HazardType.SPEED_BUMP })
        val fastest = result.options.firstOrNull { it.id == "fastest_unsafe" }
        assertNotNull(fastest)
        assertTrue(fastest!!.violations.any { it.hazardType == HazardType.SPEED_BUMP })
    }

    @Test
    fun minibusGetsSafeRouteWhenHeightLowered() {
        // Varsayılan 2,8 m minibüs (güvenlik payıyla 2,9 m) Unkapanı alt geçidinden (2,8 m) geçemez
        val minibus = VehicleProfile.defaultFor(VehicleType.MINIBUS)
        val blocked = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("unkapani-fatih"),
            profile = minibus,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertFalse(blocked.allowed)

        // Profilde yükseklik 2,6 m'ye çekilirse (güvenlik payıyla 2,7 m) aynı alt geçit kullanılabilir olur
        val lowered = minibus.copy(heightMeters = 2.6)
        val allowed = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("unkapani-fatih"),
            profile = lowered,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertTrue(allowed.allowed)
        assertEquals(1.0, allowed.softCostFactor, 1e-9)
    }

    @Test
    fun motorcycleSafeRouteAvoidsTunnel() {
        val moto = VehicleProfile.defaultFor(VehicleType.MOTORCYCLE)
        val result = routing.compute(requestFor(moto))
        val safe = result.options.first { it.id == "safe" }
        assertFalse(safe.steps.any { it.roadName.contains("Unkapanı Alt Geçidi") })
        assertTrue(safe.avoidedHazards.any { it.hazard.type == HazardType.TUNNEL })
    }

    @Test
    fun demoEngineRejectsOriginFarOutsideIstanbulNetwork() {
        // GPS ile Ankara'da bulunan kullanıcı için demo motoru uydurma rota üretmemeli
        val car = VehicleProfile.defaultFor(VehicleType.CAR)
        val result = routing.compute(
            RouteRequest(
                origin = com.yolasistani.nav.domain.model.LatLng(39.9208, 32.8541),
                destination = DemoNetworkData.defaultDestination.position,
                originName = "Mevcut Konumum",
                destinationName = DemoNetworkData.defaultDestination.name,
                profile = car,
                hourOfDay = 12,
                originNodeId = null,
                destinationNodeId = null
            )
        )
        assertTrue("Kapsam dışı konumda rota seçeneği oluşmamalı", result.options.isEmpty())
        assertNotNull(result.notice)
        assertTrue(result.notice!!.contains("kapsamı", ignoreCase = true))
    }
}
