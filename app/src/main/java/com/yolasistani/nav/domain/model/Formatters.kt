package com.yolasistani.nav.domain.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TR_LOCALE: Locale = Locale.forLanguageTag("tr-TR")

/** Mesafeyi "850 m" veya "12,4 km" biçiminde yazar. */
fun formatDistanceMeters(meters: Double): String {
    return if (meters < 1000.0) {
        "${meters.toInt()} m"
    } else {
        String.format(TR_LOCALE, "%.1f km", meters / 1000.0)
    }
}

/** Süreyi "14 dk" veya "1 sa 5 dk" biçiminde yazar. */
fun formatDurationMinutes(seconds: Double): String {
    val totalMinutes = Math.round(seconds / 60.0).toInt().coerceAtLeast(1)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "$hours sa $minutes dk" else "$totalMinutes dk"
}

/** Varış saatini (ETA) "14:32" biçiminde yazar. */
fun formatClock(epochMillis: Long): String =
    SimpleDateFormat("HH:mm", TR_LOCALE).format(Date(epochMillis))

/** Navgasyon kartındaki manevra mesafesi: "300 m", "1,2 km". */
fun formatManeuverDistance(meters: Double): String = formatDistanceMeters(meters.coerceAtLeast(0.0))

/** Pusula yönünden saat yönü açısı (0 = kuzey). */
fun normalizeHeading(degrees: Double): Float {
    val d = degrees % 360.0
    return (if (d < 0) d + 360.0 else d).toFloat()
}

/** Rota noktaları üzerinde verilen mesafedeki konumu ve o andaki yönü hesaplar. */
fun pointAlongPolyline(polyline: List<LatLng>, distanceAlongMeters: Double): Pair<LatLng, Float> {
    if (polyline.isEmpty()) return LatLng(0.0, 0.0) to 0f
    if (polyline.size == 1) return polyline[0] to 0f
    var remaining = distanceAlongMeters.coerceAtLeast(0.0)
    for (i in 0 until polyline.size - 1) {
        val a = polyline[i]
        val b = polyline[i + 1]
        val segLen = a.distanceMetersTo(b)
        if (segLen <= 0.0) continue
        if (remaining <= segLen) {
            val t = (remaining / segLen).coerceIn(0.0, 1.0)
            val lat = a.lat + (b.lat - a.lat) * t
            val lng = a.lng + (b.lng - a.lng) * t
            return LatLng(lat, lng) to normalizeHeading(a.bearingTo(b))
        }
        remaining -= segLen
    }
    val last = polyline.last()
    val beforeLast = polyline[polyline.size - 2]
    return last to normalizeHeading(beforeLast.bearingTo(last))
}

/** Rota üzerindeki konum ve o noktadaki yön (0 = kuzey, saat yönü). */
data class RoutePose(val position: LatLng, val heading: Float)

/** Yön hesabında yok sayılan, neredeyse sıfır uzunluktaki ardışık nokta çiftleri (metre). */
private const val MIN_BEARING_SEGMENT_METERS = 0.3

/**
 * Rota üzerinde [distanceAlongMeters] mesafesindeki konumu ve o noktadaki yönü hesaplar.
 *
 * [pointAlongPolyline]'dan farkı: yön yalnızca içinde bulunulan parçadan değil, önümüzdeki
 * [lookAheadMeters] kadarlık güzergâhtan da hesaplanır. Böylece ok keskin dönüşlere ve özellikle
 * U dönüşlerine yaklaşırken doğru yöne dönmeye başlar; dönüş noktasına gelindiğinde eski yönü
 * göstermez, yeni parçanın yönünü gösterir.
 */
fun routePoseAlongPolyline(
    polyline: List<LatLng>,
    distanceAlongMeters: Double,
    lookAheadMeters: Double = 6.0
): RoutePose {
    if (polyline.isEmpty()) return RoutePose(LatLng(0.0, 0.0), 0f)
    if (polyline.size == 1) return RoutePose(polyline[0], 0f)

    val d = distanceAlongMeters.coerceAtLeast(0.0)
    var cumulative = 0.0
    var lastHeading = 0.0
    var position: LatLng? = null
    var currentHeading = 0.0
    var nextHeading: Double? = null
    var distanceToNextVertex = Double.MAX_VALUE

    for (i in 0 until polyline.size - 1) {
        val a = polyline[i]
        val b = polyline[i + 1]
        val segLen = a.distanceMetersTo(b)
        val segEnd = cumulative + segLen
        if (position == null && d <= segEnd + 1e-9) {
            val t = if (segLen <= 1e-9) 1.0 else ((d - cumulative) / segLen).coerceIn(0.0, 1.0)
            position = LatLng(a.lat + (b.lat - a.lat) * t, a.lng + (b.lng - a.lng) * t)
            currentHeading = if (segLen > MIN_BEARING_SEGMENT_METERS) {
                a.bearingTo(b)
            } else {
                // Çok kısa (üst üste binen) parçada yön, bir önceki anlamlı parçadan alınır
                lastHeading
            }
            distanceToNextVertex = segEnd - d
            // Sıradaki anlamlı parçanın yönü: U dönüşünde gidiş ve dönüş parçaları üst üste
            // bindiği için kısa "kılcal" parçalar atlanır.
            for (j in i + 1 until polyline.size - 1) {
                val c = polyline[j]
                val e = polyline[j + 1]
                if (c.distanceMetersTo(e) > MIN_BEARING_SEGMENT_METERS) {
                    nextHeading = c.bearingTo(e)
                    break
                }
            }
            break
        }
        if (segLen > MIN_BEARING_SEGMENT_METERS) {
            lastHeading = a.bearingTo(b)
        }
        cumulative = segEnd
    }

    if (position == null) {
        // Mesafe poligonun sonunu aştı: son nokta ve son anlamlı parçanın yönü
        return RoutePose(polyline.last(), normalizeHeading(lastHeading))
    }

    var heading = currentHeading
    val next = nextHeading
    if (next != null && lookAheadMeters > 0.0 && distanceToNextVertex < lookAheadMeters) {
        val blend = (1.0 - distanceToNextVertex / lookAheadMeters).coerceIn(0.0, 1.0)
        // Açı farkı en kısa yoldan (-180..180) hesaplanır; 180 derecelik U dönüşünde bile
        // ok aniden sıçramaz, köşeye yaklaştıkça döner.
        val delta = ((next - heading + 540.0) % 360.0) - 180.0
        heading += delta * blend
    }
    return RoutePose(position, normalizeHeading(heading))
}

/** Toplam poligon uzunluğu (metre). */
fun polylineLengthMeters(polyline: List<LatLng>): Double {
    var total = 0.0
    for (i in 0 until polyline.size - 1) {
        total += polyline[i].distanceMetersTo(polyline[i + 1])
    }
    return total
}

/**
 * Kaçınılan engelleri tek satırlık Türkçe özete çevirir.
 * Örn: "2,8 m alçak geçit (Unkapanı Alt Geçidi), 1 dar sokak (Balat – Fener dar sokakları)"
 */
fun summarizeAvoidedHazards(avoided: List<AvoidedHazard>): String {
    if (avoided.isEmpty()) return ""
    val parts = mutableListOf<String>()

    avoided.filter { it.hazard.type == HazardType.LOW_CLEARANCE }.forEach { item ->
        val limit = item.hazard.maxHeightMeters
        val text = if (limit != null) {
            String.format(TR_LOCALE, "%.1f m alçak geçit (%s)", limit, item.hazard.name)
        } else {
            "Alçak geçit (${item.hazard.name})"
        }
        parts.add(text)
    }

    avoided.filter { it.hazard.type != HazardType.LOW_CLEARANCE }
        .groupBy { it.hazard.type }
        .forEach { (type, items) ->
            val label = when (type) {
                HazardType.LOW_GROUND -> "bozuk satıh"
                HazardType.WEIGHT_LIMIT -> "ağırlık sınırı"
                HazardType.WIDTH_LIMIT -> "dar sokak / genişlik sınırı"
                HazardType.LENGTH_LIMIT -> "keskin dönüş / uzunluk sınırı"
                HazardType.TRUCK_BAN -> "kamyon yasağı"
                HazardType.MOTORCYCLE_BAN -> "motosiklet yasağı"
                HazardType.SPEED_BUMP -> "yüksek kasis"
                HazardType.STEEP_RAMP -> "dik rampa"
                HazardType.TUNNEL -> "tünel"
                HazardType.BRIDGE -> "köprü kısıtlaması"
                HazardType.LOW_CLEARANCE -> "alçak geçit"
            }
            val names = items.joinToString(", ") { it.hazard.name }
            parts.add("${items.size} $label ($names)")
        }

    return parts.joinToString("; ")
}
