package com.yolasistani.nav.domain.model

import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Basit enlem/boylam noktası. */
data class LatLng(val lat: Double, val lng: Double) {
    /** Haversine formülüyle metre cinsinden mesafe. */
    fun distanceMetersTo(other: LatLng): Double {
        val earthRadius = 6_371_000.0
        val dLat = Math.toRadians(other.lat - lat)
        val dLng = Math.toRadians(other.lng - lng)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat)) * cos(Math.toRadians(other.lat)) * sin(dLng / 2).pow(2)
        return 2 * earthRadius * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Bu noktadan diğerine pusula yönü (0 = kuzey, 90 = doğu). */
    fun bearingTo(other: LatLng): Double {
        val lat1 = Math.toRadians(lat)
        val lat2 = Math.toRadians(other.lat)
        val dLng = Math.toRadians(other.lng - lng)
        val y = sin(dLng) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLng)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }
}

enum class VehicleType(val label: String) {
    CAR("Otomobil"),
    MOTORCYCLE("Motosiklet"),
    MINIBUS("Minibüs"),
    TRUCK("Kamyon")
}

/**
 * Araca özel rota ve kısıtlama profili. Kullanıcı her alanı özelleştirebilir,
 * profil DataStore ile kalıcı olarak saklanır.
 */
data class VehicleProfile(
    val type: VehicleType,
    val heightMeters: Double,
    val widthMeters: Double,
    val lengthMeters: Double,
    val totalWeightTons: Double,
    val axleWeightTons: Double,
    val avoidLowClearance: Boolean = true,
    val avoidSpeedBumps: Boolean = true,
    val avoidTunnels: Boolean = false,
    val preferHighways: Boolean = false,
    val avoidTolls: Boolean = false,
    val hazmat: Boolean = false,
    val avoidTruckRestrictedHours: Boolean = true,
    val avoidNarrowStreets: Boolean = true,
    val avoidSharpTurns: Boolean = true
) {
    /** Gabari ölçüsüne güvenlik payı (10 cm) eklenmiş yükseklik. */
    val effectiveHeightMeters: Double get() = heightMeters + 0.10

    /** Harita üstünde gösterilen kritik araç bilgisi rozeti. */
    val badge: String
        get() = when (type) {
            VehicleType.CAR -> String.format(Locale.US, "Otomobil • %.1fm", heightMeters)
            VehicleType.MOTORCYCLE -> String.format(Locale.US, "Motosiklet • %.0f kg", totalWeightTons * 1000)
            VehicleType.MINIBUS -> String.format(Locale.US, "Minibüs • %.1fm / %.1ft", heightMeters, totalWeightTons)
            VehicleType.TRUCK -> String.format(Locale.US, "Kamyon • %.1fm / %.1ft", heightMeters, totalWeightTons)
        }

    companion object {
        fun defaultFor(type: VehicleType): VehicleProfile = when (type) {
            VehicleType.CAR -> VehicleProfile(
                type = type,
                heightMeters = 1.5,
                widthMeters = 1.85,
                lengthMeters = 4.5,
                totalWeightTons = 1.6,
                axleWeightTons = 0.8,
                avoidLowClearance = true,
                avoidSpeedBumps = true,
                avoidTunnels = false,
                preferHighways = false,
                avoidNarrowStreets = false,
                avoidSharpTurns = false
            )

            VehicleType.MOTORCYCLE -> VehicleProfile(
                type = type,
                heightMeters = 1.4,
                widthMeters = 0.8,
                lengthMeters = 2.1,
                totalWeightTons = 0.3,
                axleWeightTons = 0.15,
                avoidLowClearance = false,
                avoidSpeedBumps = false,
                avoidTunnels = true,
                preferHighways = true,
                avoidNarrowStreets = false,
                avoidSharpTurns = false
            )

            VehicleType.MINIBUS -> VehicleProfile(
                type = type,
                heightMeters = 2.8,
                widthMeters = 2.1,
                lengthMeters = 6.0,
                totalWeightTons = 3.5,
                axleWeightTons = 1.8,
                avoidLowClearance = true,
                avoidSpeedBumps = true,
                avoidTunnels = false,
                preferHighways = false,
                avoidNarrowStreets = true,
                avoidSharpTurns = true
            )

            VehicleType.TRUCK -> VehicleProfile(
                type = type,
                heightMeters = 4.1,
                widthMeters = 2.5,
                lengthMeters = 16.5,
                totalWeightTons = 18.0,
                axleWeightTons = 10.0,
                avoidLowClearance = true,
                avoidSpeedBumps = true,
                avoidTunnels = false,
                preferHighways = true,
                avoidNarrowStreets = true,
                avoidSharpTurns = true
            )
        }
    }
}

enum class HazardType(val label: String) {
    LOW_CLEARANCE("Alçak geçit / köprü"),
    LOW_GROUND("Alçak zemin / bozuk satıh"),
    WEIGHT_LIMIT("Ağırlık sınırı"),
    WIDTH_LIMIT("Genişlik / dar sokak"),
    LENGTH_LIMIT("Uzunluk / keskin dönüş"),
    TRUCK_BAN("Kamyon yasağı"),
    MOTORCYCLE_BAN("Motosiklet yasağı"),
    SPEED_BUMP("Yüksek kasis"),
    STEEP_RAMP("Dik rampa"),
    TUNNEL("Tünel"),
    BRIDGE("Köprü")
}

/** Haritada işaretlenen kısıtlama / tehlike noktası. */
data class MapHazard(
    val id: String,
    val position: LatLng,
    val type: HazardType,
    val name: String,
    val description: String,
    val maxHeightMeters: Double? = null,
    val maxWeightTons: Double? = null,
    val maxWidthMeters: Double? = null,
    val maxLengthMeters: Double? = null,
    val severity: Int = 1,
    val roadSegmentIds: List<String> = emptyList()
) {
    val isDanger: Boolean get() = severity >= 2
}

enum class RoadClass(val label: String) {
    HIGHWAY("Otoyol / Çevre Yolu"),
    ARTERIAL("Ana Arter"),
    LOCAL("Cadde"),
    STREET("Sokak")
}

/** Bir yol kesimine ait ham kısıtlama etiketleri (OSM etiketlerinin karşılığı). */
data class EdgeConstraints(
    val maxHeightMeters: Double? = null,
    val maxWeightTons: Double? = null,
    val maxWidthMeters: Double? = null,
    val maxLengthMeters: Double? = null,
    val smoothness: String? = null,
    val surface: String? = null,
    val noTruck: Boolean = false,
    val noMotorcycle: Boolean = false,
    val truckRestrictedHours: Boolean = false,
    val speedBump: Boolean = false,
    val steepRamp: Boolean = false,
    val narrowStreet: Boolean = false,
    val sharpTurn: Boolean = false,
    val tunnel: Boolean = false,
    val bridge: Boolean = false,
    val toll: Boolean = false
)

data class RoadNode(
    val id: String,
    val name: String,
    val position: LatLng
)

data class RoadEdge(
    val id: String,
    val from: String,
    val to: String,
    val name: String,
    val roadClass: RoadClass,
    val speedKmh: Double,
    val lengthMeters: Double,
    val constraints: EdgeConstraints = EdgeConstraints(),
    val hazardIds: List<String> = emptyList()
)

/** Arama sonucu / seçilebilir hedef noktası. */
data class Place(
    val id: String,
    val name: String,
    val subtitle: String,
    val position: LatLng,
    val nodeId: String? = null
)

enum class ManeuverType {
    DEPART,
    STRAIGHT,
    SLIGHT_LEFT,
    SLIGHT_RIGHT,
    TURN_LEFT,
    TURN_RIGHT,
    SHARP_LEFT,
    SHARP_RIGHT,
    UTURN,
    MERGE,
    ROUNDABOUT,
    ARRIVE
}

/** Tek bir manevra adımı (turn-by-turn). */
data class RouteStep(
    val index: Int,
    val maneuver: ManeuverType,
    val roadName: String,
    val instruction: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val startPoint: LatLng,
    val endPoint: LatLng,
    val speedLimitKmh: Int,
    val warnings: List<String> = emptyList()
)

/** Rota üzerinde araca uymayan bir kısıtlama. */
data class RouteViolation(
    val hazardType: HazardType,
    val title: String,
    val reason: String,
    val position: LatLng,
    val hazardId: String? = null
)

/** Seçilen rota için motor tarafından elenen tehlike bilgisi. */
data class AvoidedHazard(
    val hazard: MapHazard,
    val reason: String
)

enum class RouteSource { DEMO, VALHALLA }

/** Trafik akış durumu: yeşil (akıcı) → sarı (hafif) → turuncu (yoğun) → kırmızı (ağır). */
enum class TrafficLevel(val label: String) {
    FREE_FLOW("Akıcı"),
    LIGHT("Hafif"),
    HEAVY("Yoğun"),
    SEVERE("Ağır")
}

/** Rota poligonunun trafik seviyesine göre renklendirilen bir parçası. */
data class TrafficSpan(
    val points: List<LatLng>,
    val level: TrafficLevel
)

data class RouteOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val polyline: List<LatLng>,
    val steps: List<RouteStep>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val isSafeForVehicle: Boolean,
    val avoidedHazards: List<AvoidedHazard> = emptyList(),
    val violations: List<RouteViolation> = emptyList(),
    val summary: String = "",
    val isRecommended: Boolean = false,
    val source: RouteSource = RouteSource.DEMO,
    /** Trafik verisi varsa (ör. TomTom) rota parçaları; yoksa boş (rota mavi çizilir). */
    val trafficSpans: List<TrafficSpan> = emptyList()
)

data class RouteResult(
    val options: List<RouteOption>,
    val recommendedId: String?,
    val notice: String?,
    val source: RouteSource,
    val eliminatedEdgeCount: Int = 0
)

enum class RoutingMode(val label: String) {
    DEMO("Demo (Çevrimdışı)"),
    ONLINE("Canlı (Valhalla + OSM)")
}

enum class ThemeMode(val label: String) {
    AUTO("Otomatik"),
    DAY("Gündüz"),
    NIGHT("Gece")
}
