package com.yolasistani.nav.domain.engine

import com.yolasistani.nav.domain.model.EdgeConstraints
import com.yolasistani.nav.domain.model.HazardType
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapHazard
import com.yolasistani.nav.domain.model.RoadEdge
import com.yolasistani.nav.domain.model.RoadNode
import com.yolasistani.nav.domain.model.RouteViolation
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import java.util.Calendar
import java.util.Locale

/** Bir yol kesiminin seçili araç için değerlendirme sonucu. */
data class ConstraintEvaluation(
    val violations: List<RouteViolation>,
    val softCostFactor: Double,
    val warnings: List<String>
) {
    val allowed: Boolean get() = violations.isEmpty()
    val primaryViolation: RouteViolation? get() = violations.firstOrNull()
}

/**
 * Akıllı Engelden Kaçınma Motoru (Constraint Avoidance Engine).
 *
 * Her yol kesimini seçili araç profilinin ölçüleri ve tercihleriyle karşılaştırır:
 *  - Gabari (maxheight) ve alçak zemin / bozuk satıh / dik rampa / kasis
 *  - Ağırlık (maxweight), genişlik (maxwidth), uzunluk (maxlength)
 *  - Kamyon / motosiklet yasakları ve kamyon yasak saatleri
 *  - Dar sokak, keskin dönüş, tünel, köprü, ücretli yol tercihleri
 *
 * Kural ihlali olan segmentler "yasak" (eliminasyon) listesine girer,
 * ihlal olmayan ama tercihe aykırı segmentler ise maliyet çarpanıyla cezalandırılır.
 */
class ConstraintAvoidanceEngine {

    fun evaluate(
        edge: RoadEdge,
        profile: VehicleProfile,
        hourOfDay: Int = currentHour(),
        nodesById: Map<String, RoadNode> = emptyMap(),
        hazardsById: Map<String, MapHazard> = emptyMap()
    ): ConstraintEvaluation {
        val c = edge.constraints
        val violations = mutableListOf<RouteViolation>()
        val warnings = mutableListOf<String>()

        fun positionFor(hazardId: String?): LatLng {
            hazardId?.let { hazardsById[it] }?.let { return it.position }
            val a = nodesById[edge.from]?.position
            val b = nodesById[edge.to]?.position
            return if (a != null && b != null) LatLng((a.lat + b.lat) / 2, (a.lng + b.lng) / 2) else LatLng(0.0, 0.0)
        }

        fun hazardIdFor(type: HazardType): String? =
            edge.hazardIds.firstOrNull { hazardsById[it]?.type == type } ?: edge.hazardIds.firstOrNull()

        fun block(type: HazardType, title: String, reason: String) {
            violations.add(RouteViolation(type, title, reason, positionFor(hazardIdFor(type)), hazardIdFor(type)))
        }

        // 1) Gabari / alçak geçit
        c.maxHeightMeters?.let { limit ->
            if (profile.effectiveHeightMeters > limit) {
                block(
                    HazardType.LOW_CLEARANCE,
                    "${formatMeters(limit)} alçak geçit",
                    String.format(
                        Locale.US,
                        "Araç gabarisi %.2f m (güvenlik payı dahil), geçit yüksekliği %.2f m",
                        profile.effectiveHeightMeters,
                        limit
                    )
                )
            }
        }

        // 2) Ağırlık sınırı (köprü vb.)
        c.maxWeightTons?.let { limit ->
            if (profile.totalWeightTons > limit) {
                block(
                    HazardType.WEIGHT_LIMIT,
                    "${formatTons(limit)} ağırlık sınırı",
                    String.format(
                        Locale.US,
                        "Araç ağırlığı %.1f t, izin verilen en fazla %.1f t",
                        profile.totalWeightTons,
                        limit
                    )
                )
            }
        }

        // 3) Genişlik sınırı
        c.maxWidthMeters?.let { limit ->
            if (profile.widthMeters > limit) {
                block(
                    HazardType.WIDTH_LIMIT,
                    "${formatMeters(limit)} genişlik sınırı",
                    String.format(
                        Locale.US,
                        "Araç genişliği %.2f m, izin verilen en fazla %.2f m",
                        profile.widthMeters,
                        limit
                    )
                )
            }
        }

        // 4) Uzunluk sınırı
        c.maxLengthMeters?.let { limit ->
            if (profile.lengthMeters > limit) {
                block(
                    HazardType.LENGTH_LIMIT,
                    "${formatMeters(limit)} uzunluk sınırı",
                    String.format(
                        Locale.US,
                        "Araç uzunluğu %.1f m, izin verilen en fazla %.1f m",
                        profile.lengthMeters,
                        limit
                    )
                )
            }
        }

        // 5) Kamyon yasağı (kalıcı veya saat bazlı)
        if (profile.type == VehicleType.TRUCK) {
            if (c.noTruck) {
                block(HazardType.TRUCK_BAN, "Kamyon girişi yasak", "Bu yol kesimine kamyon girişi yasaktır")
            } else if (c.truckRestrictedHours && profile.avoidTruckRestrictedHours &&
                (hourOfDay in 7..9 || hourOfDay in 17..19)
            ) {
                block(
                    HazardType.TRUCK_BAN,
                    "Kamyon yasak saatleri (07-10 / 17-20)",
                    "Saat ${String.format(Locale.US, "%02d:00", hourOfDay)} itibarıyla kamyon girişi kısıtlıdır"
                )
            }
            if (c.tunnel && profile.hazmat) {
                block(
                    HazardType.TRUCK_BAN,
                    "Tehlikeli madde tünel yasağı",
                    "Tehlikeli madde taşıyan araçlar tünellere giremez"
                )
            }
        }

        // 6) Motosiklet yasağı
        if (profile.type == VehicleType.MOTORCYCLE && c.noMotorcycle) {
            block(HazardType.MOTORCYCLE_BAN, "Motosiklet girişi yasak", "Bu yol kesimine motosiklet girişi yasaktır")
        }

        // 7) Dar sokak (minibüs / kamyon)
        val heavyVehicle = profile.type == VehicleType.TRUCK ||
            (profile.type == VehicleType.MINIBUS && profile.avoidNarrowStreets)
        if (c.narrowStreet && heavyVehicle) {
            block(
                HazardType.WIDTH_LIMIT,
                "Dar sokak",
                "Dar sokak: geniş araçlar için manevra güvenli değil"
            )
        }

        // 8) Keskin dönüş (minibüs / kamyon)
        val longVehicle = profile.type == VehicleType.TRUCK ||
            (profile.type == VehicleType.MINIBUS && profile.avoidSharpTurns)
        if (c.sharpTurn && longVehicle) {
            block(
                HazardType.LENGTH_LIMIT,
                "Keskin dönüş",
                "Keskin dönüş: uzun araçlar için dönüş yarıçapı yetersiz"
            )
        }

        // 9) Alçak zemin / bozuk satıh
        val badSurface = isBadSurface(c)
        if (badSurface && profile.avoidLowClearance) {
            block(
                HazardType.LOW_GROUND,
                "Bozuk satıh / alçak zemin",
                "Alçak şasi ve bozuk zemin riski (${describeSurface(c)})"
            )
        }

        // 10) Dik rampa (alçak şasi)
        if (c.steepRamp && profile.avoidLowClearance && profile.type == VehicleType.CAR) {
            block(HazardType.STEEP_RAMP, "Dik rampa", "Dik rampa: alçak şasi ile araç altı sürtme riski")
        }

        // 11) Yüksek kasis (otomobil tercihi)
        if (c.speedBump && profile.avoidSpeedBumps && profile.type == VehicleType.CAR) {
            block(HazardType.SPEED_BUMP, "Yüksek kasis", "Yüksek kasis: alçak şasi ile sürtme riski")
        }

        // 12) Tünel kaçınma tercihi (motosiklet vb.)
        if (c.tunnel && profile.avoidTunnels) {
            block(HazardType.TUNNEL, "Tünel", "Tünel tercihiniz nedeniyle bu güzergâh kullanılmadı")
        }

        // ---- Yumuşak (maliyet) cezaları ----
        var factor = 1.0

        if (c.toll && profile.avoidTolls) factor *= 1.45

        if (profile.preferHighways) {
            factor *= when (edge.roadClass) {
                com.yolasistani.nav.domain.model.RoadClass.HIGHWAY -> 0.88
                com.yolasistani.nav.domain.model.RoadClass.ARTERIAL -> 0.98
                com.yolasistani.nav.domain.model.RoadClass.LOCAL -> 1.10
                com.yolasistani.nav.domain.model.RoadClass.STREET -> 1.28
            }
        } else if (profile.type == VehicleType.MOTORCYCLE) {
            // Viraj ve şerit odaklı güvenli rota: dar/kıvrımlı yolları cezalandır
            if (c.sharpTurn || c.narrowStreet) factor *= 1.35
        }

        if (badSurface && !profile.avoidLowClearance) {
            // Alçak şasi kaçınması kapalı olsa bile motosiklet için bozuk zemin risklidir
            if (profile.type == VehicleType.MOTORCYCLE) factor *= 1.5
        }

        // ---- Sürüş uyarıları (eliminasyon değil, bilgilendirme) ----
        if (profile.type == VehicleType.MOTORCYCLE && c.bridge) {
            warnings.add("Köprüde yan rüzgâr riskine dikkat edin")
        }
        if (profile.type == VehicleType.MOTORCYCLE && c.tunnel && !profile.avoidTunnels) {
            warnings.add("Tünelde görüş ve şerit güvenliğine dikkat edin")
        }
        if (profile.type == VehicleType.TRUCK && c.steepRamp) {
            warnings.add("Dik rampa: düşük vites ve motor freni önerilir")
        }
        if (profile.hazmat && (c.tunnel || c.bridge)) {
            warnings.add("Tehlikeli madde güzergâh kuralları geçerli")
        }
        if (c.speedBump && !profile.avoidSpeedBumps) {
            warnings.add("Yüksek kasis: yavaşlayın")
        }
        if (c.bridge && profile.type == VehicleType.TRUCK && profile.totalWeightTons > 10.0) {
            warnings.add("Ağır vasıta ile köprü geçişi: şerit ihlal etmeyin")
        }

        return ConstraintEvaluation(violations, factor.coerceIn(0.5, 3.0), warnings)
    }

    /** Rota kesimleri arasında araca uymayanları raporlar. */
    fun evaluateEdges(
        edges: List<RoadEdge>,
        profile: VehicleProfile,
        hourOfDay: Int = currentHour(),
        nodesById: Map<String, RoadNode> = emptyMap(),
        hazardsById: Map<String, MapHazard> = emptyMap()
    ): List<RouteViolation> =
        edges.flatMap { evaluate(it, profile, hourOfDay, nodesById, hazardsById).violations }
            .distinctBy { it.hazardId ?: (it.hazardType.name + it.title + it.position) }

    private fun isBadSurface(c: EdgeConstraints): Boolean {
        val smoothness = c.smoothness?.lowercase(Locale.ROOT)
        val surface = c.surface?.lowercase(Locale.ROOT)
        val badSmoothness = smoothness in setOf("bad", "very_bad", "horrible", "very_horrible", "impassable")
        val badSurface = surface in setOf("unpaved", "gravel", "dirt", "ground", "cobblestone", "grass", "sand", "mud")
        return badSmoothness || badSurface
    }

    private fun describeSurface(c: EdgeConstraints): String {
        val parts = mutableListOf<String>()
        c.smoothness?.let { parts.add("satıh: $it") }
        c.surface?.let { parts.add("zemin: $it") }
        return if (parts.isEmpty()) "bozuk satıh" else parts.joinToString(", ")
    }

    companion object {
        fun currentHour(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

        fun formatMeters(value: Double): String = String.format(Locale.US, "%.1f m", value)

        fun formatTons(value: Double): String = String.format(Locale.US, "%.1f t", value)
    }
}
