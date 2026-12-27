package com.yolasistani.nav

import com.yolasistani.nav.data.demo.DemoNetworkData
import com.yolasistani.nav.data.routing.DemoRoutingRepository
import com.yolasistani.nav.domain.engine.ConstraintAvoidanceEngine
import com.yolasistani.nav.domain.model.HazardType
import com.yolasistani.nav.domain.model.RouteSource
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import com.yolasistani.nav.domain.repository.RouteRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConstraintEngineTest {

    private val engine = ConstraintAvoidanceEngine()
    private val routing = DemoRoutingRepository(engine)

    @Test
    fun truckAvoidsLowUnderpassAndUsesSafeRoute() {
        val profile = VehicleProfile.defaultFor(VehicleType.TRUCK)
        val result = routing.compute(
            RouteRequest(
                origin = DemoNetworkData.defaultOrigin.position,
                destination = DemoNetworkData.defaultDestination.position,
                originName = DemoNetworkData.defaultOrigin.name,
                destinationName = DemoNetworkData.defaultDestination.name,
                profile = profile,
                hourOfDay = 12,
                originNodeId = DemoNetworkData.DEFAULT_ORIGIN_NODE_ID,
                destinationNodeId = DemoNetworkData.DEFAULT_DESTINATION_NODE_ID
            )
        )

        assertEquals(RouteSource.DEMO, result.source)
        val safe = result.options.first { it.id == "safe" }
        assertTrue(safe.isSafeForVehicle)
        assertTrue(safe.avoidedHazards.any { it.hazard.type == HazardType.LOW_CLEARANCE })
        assertNotNull(result.notice)

        val fastest = result.options.firstOrNull { it.id == "fastest_unsafe" }
        assertNotNull("Kısıtlı en hızlı rota karşılaştırma için üretilmeli", fastest)
        assertFalse(fastest!!.isSafeForVehicle)
        assertTrue(fastest.violations.any { it.hazardType == HazardType.LOW_CLEARANCE })

        // Güvenli rota Unkapanı alt geçidinden geçmemeli
        val unkapaniEdge = DemoNetworkData.edgesById.getValue("unkapani-fatih")
        val unkapaniPoints = setOf(unkapaniEdge.from, unkapaniEdge.to)
        val safeSteps = safe.steps.map { it.roadName }
        assertFalse(safeSteps.any { it.contains("Unkapanı Alt Geçidi") })
        assertTrue(unkapaniPoints.isNotEmpty())
    }

    @Test
    fun minibusAvoidsTwoPointEightMeterUnderpass() {
        val profile = VehicleProfile.defaultFor(VehicleType.MINIBUS)
        val evaluation = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("unkapani-fatih"),
            profile = profile,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertFalse(evaluation.allowed)
        assertEquals(HazardType.LOW_CLEARANCE, evaluation.primaryViolation?.hazardType)
    }

    @Test
    fun heavyTruckBlockedOnWeightLimitedBridge() {
        val truck = VehicleProfile.defaultFor(VehicleType.TRUCK)
        val bridgeEval = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("halicioglu-ayvansaray"),
            profile = truck,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertFalse(bridgeEval.allowed)
        assertEquals(HazardType.WEIGHT_LIMIT, bridgeEval.primaryViolation?.hazardType)

        val car = VehicleProfile.defaultFor(VehicleType.CAR)
        val carEval = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("halicioglu-ayvansaray"),
            profile = car,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertTrue(carEval.allowed)
    }

    @Test
    fun motorcycleAvoidsTunnelAndBannedRoad() {
        val moto = VehicleProfile.defaultFor(VehicleType.MOTORCYCLE)
        val tunnelEval = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("unkapani-fatih"),
            profile = moto,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertFalse(tunnelEval.allowed)
        assertEquals(HazardType.TUNNEL, tunnelEval.primaryViolation?.hazardType)

        val bannedEval = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("florya-avcilar-e5"),
            profile = moto,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertFalse(bannedEval.allowed)
        assertEquals(HazardType.MOTORCYCLE_BAN, bannedEval.primaryViolation?.hazardType)
    }

    @Test
    fun lowChassisCarAvoidsSpeedBumpUnderpass() {
        val car = VehicleProfile.defaultFor(VehicleType.CAR)
        val evaluation = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("unkapani-fatih"),
            profile = car,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertFalse(evaluation.allowed)
        assertEquals(HazardType.SPEED_BUMP, evaluation.primaryViolation?.hazardType)

        // Kasis kaçınması kapatılırsa aynı alt geçit otomobil için kullanılabilir olmalı
        val relaxed = car.copy(avoidSpeedBumps = false)
        val relaxedEval = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("unkapani-fatih"),
            profile = relaxed,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertTrue(relaxedEval.allowed)
    }

    @Test
    fun truckRestrictedHoursBlockCityCenterEdge() {
        val truck = VehicleProfile.defaultFor(VehicleType.TRUCK)
        val rushHour = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("fatih-topkapi"),
            profile = truck,
            hourOfDay = 8,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertFalse(rushHour.allowed)
        assertEquals(HazardType.TRUCK_BAN, rushHour.primaryViolation?.hazardType)

        val midday = engine.evaluate(
            edge = DemoNetworkData.edgesById.getValue("fatih-topkapi"),
            profile = truck,
            hourOfDay = 12,
            nodesById = DemoNetworkData.nodesById,
            hazardsById = DemoNetworkData.hazardsById
        )
        assertTrue(midday.allowed)
    }
}
