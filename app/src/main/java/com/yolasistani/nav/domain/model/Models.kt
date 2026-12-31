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

/** Arama sonucunun OpenStreetMap türüne göre insan okunur kategorisi (liste rozetleri ve sıralama için). */
enum class PlaceCategory(val label: String) {
    /** İl / ilçe / mahalle gibi idari alanlar; çok kelimeli aramada konum çıpası olarak kullanılır. */
    AREA("Bölge"),
    /** Sokak, cadde, bulvar. */
    ADDRESS("Adres"),
    /** Apartman / iş hanı gibi binalar. */
    BUILDING("Bina"),
    CAFE("Kafe"),
    RESTAURANT("Restoran"),
    SHOP("Mağaza"),
    MALL("AVM"),
    COMPANY("Şirket / Ofis"),
    HOTEL("Otel"),
    FUEL("Benzinlik"),
    PHARMACY("Eczane"),
    HEALTH("Sağlık"),
    BANK("Banka"),
    PARKING("Otopark"),
    EDUCATION("Eğitim"),
    WORSHIP("İbadet Yeri"),
    PARK("Park"),
    TRANSPORT("Ulaşım"),
    OTHER("İşletme");

    /** Listede rozet olarak gösterilmeye değer işletme/tesis türleri. */
    val isPoi: Boolean
        get() = this != AREA && this != ADDRESS && this != BUILDING

    companion object {
        private val cafeValues = setOf("cafe", "coffee_shop", "ice_cream")
        private val restaurantValues = setOf("restaurant", "fast_food", "food_court", "bar", "pub", "biergarten")
        private val shopValues = setOf(
            "supermarket", "convenience", "bakery", "butcher", "greengrocer", "clothes", "shoes",
            "electronics", "mobile_phone", "furniture", "hardware", "doityourself", "jewelry",
            "hairdresser", "beauty", "books", "stationery", "florist", "pet", "gift", "toys",
            "bicycle", "car", "car_repair", "car_parts", "tobacco", "alcohol", "cosmetics",
            "sports", "optician", "bag", "department_store", "kiosk", "mall"
        )
        private val healthValues = setOf("hospital", "clinic", "doctors", "dentist", "veterinary")
        private val educationValues = setOf("school", "university", "college", "kindergarten", "library")
        private val transportValues = setOf(
            "bus_stop", "bus_station", "platform", "stop", "station", "halt", "tram_stop",
            "subway_entrance", "ferry_terminal", "taxi", "aerodrome", "fuel_station"
        )
        private val parkValues = setOf("park", "garden", "nature_reserve", "playground", "recreation_ground")
        private val placeValues = setOf(
            "city", "town", "village", "hamlet", "suburb", "neighbourhood", "quarter", "borough",
            "municipality", "county", "state", "province", "region", "locality", "isolated_dwelling", "island"
        )
        private val hotelValues = setOf("hotel", "motel", "hostel", "apartment", "guest_house", "resort")

        /** OSM (anahtar, değer) çiftini uygulama kategorisine çevirir; bilinmiyorsa null. */
        fun fromOsm(key: String?, value: String?): PlaceCategory? {
            val k = key.orEmpty().lowercase(Locale.US)
            val v = value.orEmpty().lowercase(Locale.US)
            return when (k) {
                "place" -> if (v in placeValues) AREA else null
                "boundary" -> if (v == "administrative") AREA else null
                "highway" -> if (v in transportValues) TRANSPORT else ADDRESS
                "building" -> BUILDING
                "amenity" -> when (v) {
                    in cafeValues -> CAFE
                    in restaurantValues -> RESTAURANT
                    "pharmacy" -> PHARMACY
                    in healthValues -> HEALTH
                    "bank", "atm", "bureau_de_change" -> BANK
                    "fuel", "charging_station" -> FUEL
                    "parking" -> PARKING
                    in educationValues -> EDUCATION
                    "place_of_worship" -> WORSHIP
                    in transportValues -> TRANSPORT
                    "marketplace" -> SHOP
                    else -> null
                }
                "shop" -> when (v) {
                    "mall" -> MALL
                    "chemist" -> PHARMACY
                    in shopValues -> SHOP
                    else -> OTHER
                }
                "office" -> COMPANY
                "tourism" -> when (v) {
                    in hotelValues -> HOTEL
                    "park", "garden" -> PARK
                    else -> OTHER
                }
                "leisure" -> when (v) {
                    in parkValues -> PARK
                    else -> OTHER
                }
                "railway", "public_transport", "aeroway" -> TRANSPORT
                "landuse" -> null
                else -> null
            }
        }
    }
}

/** Arama sonucu / seçilebilir hedef noktası. */
data class Place(
    val id: String,
    val name: String,
    val subtitle: String,
    val position: LatLng,
    val nodeId: String? = null,
    /** Arama sonucunun türü (kafe, plaza, sokak, ilçe…); bilinmiyorsa null. */
    val category: PlaceCategory? = null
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

enum class RouteSource { DEMO, LIVE }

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
    ONLINE("Canlı (İnternet + OSM)")
}

enum class ThemeMode(val label: String) {
    AUTO("Otomatik"),
    DAY("Gündüz"),
    NIGHT("Gece")
}

/**
 * Harita görünümü seçenekleri.
 * [AUTO] uygulama temasına göre seçer: gündüz [STANDARD], gece [NIGHT].
 */
enum class MapStyle(val label: String, val description: String) {
    AUTO("Otomatik", "Gündüz Standart, gece Koyu harita"),
    STANDARD("Standart", "Klasik OpenStreetMap görünümü"),
    NIGHT("Gece (Koyu)", "Koyu zemin, okunaklı sokak yazıları — gece sürüşü için"),
    LIGHT("Açık (Sade)", "Sade, az renkli açık harita"),
    SATELLITE("Uydu", "Gerçek uydu görüntüsü"),
    TERRAIN("Arazi / Topo", "Topografik, yükselti gölgeli harita")
}

/** Tema tercihi ve gündüz/gece kararından haritada kullanılacak kesin stili seçer. */
fun resolveMapStyle(style: MapStyle, darkTheme: Boolean): MapStyle = when (style) {
    MapStyle.AUTO -> if (darkTheme) MapStyle.NIGHT else MapStyle.STANDARD
    else -> style
}
