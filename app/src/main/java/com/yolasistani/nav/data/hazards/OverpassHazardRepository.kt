package com.yolasistani.nav.data.hazards

import com.yolasistani.nav.data.demo.DemoNetworkData
import com.yolasistani.nav.data.remote.ApiConfig
import com.yolasistani.nav.data.remote.HttpClient
import com.yolasistani.nav.domain.model.HazardType
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapHazard
import com.yolasistani.nav.domain.repository.HazardRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** Çevrimdışı demo tehlike noktalarını döndüren depo. */
class DemoHazardRepository : HazardRepository {
    override suspend fun getHazards(): List<MapHazard> = DemoNetworkData.hazards
}

/**
 * OpenStreetMap Overpass API üzerinden İstanbul sınırları içindeki gerçek kısıtlama
 * etiketlerini (maxheight, maxweight, maxwidth, maxlength, smoothness, surface,
 * height_restrictor) çekip harita işaretlerine dönüştürür.
 */
class OverpassHazardRepository : HazardRepository {

    override suspend fun getHazards(): List<MapHazard> = withContext(Dispatchers.IO) {
        val query = buildQuery()
        val url = "${ApiConfig.OVERPASS_URL}?data=${URLEncoder.encode(query, StandardCharsets.UTF_8.name())}"
        val response = HttpClient.get(url)
        if (response.code !in 200..299) {
            throw IllegalStateException("Overpass HTTP ${response.code}")
        }
        parseElements(response.body)
    }

    private fun buildQuery(): String {
        val s = ApiConfig.ISTANBUL_SOUTH
        val w = ApiConfig.ISTANBUL_WEST
        val n = ApiConfig.ISTANBUL_NORTH
        val e = ApiConfig.ISTANBUL_EAST
        val bbox = "($s,$w,$n,$e)"
        return buildString {
            append("[out:json][timeout:20];")
            append("(")
            append("node[\"maxheight\"]$bbox;")
            append("way[\"maxheight\"]$bbox;")
            append("node[\"maxweight\"]$bbox;")
            append("way[\"maxweight\"]$bbox;")
            append("node[\"maxwidth\"]$bbox;")
            append("way[\"maxwidth\"]$bbox;")
            append("way[\"maxlength\"]$bbox;")
            append("way[\"smoothness\"~\"bad|very_bad|horrible\"]$bbox;")
            append("way[\"surface\"~\"^(unpaved|gravel|cobblestone)$\"]$bbox;")
            append("node[\"barrier\"=\"height_restrictor\"]$bbox;")
            append(");")
            append("out center 120;")
        }
    }

    internal fun parseElements(body: String): List<MapHazard> {
        val root = JSONObject(body)
        val elements = root.optJSONArray("elements") ?: JSONArray()
        val result = mutableListOf<MapHazard>()

        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val position = readPosition(el) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val type = el.optString("type", "node")
            val osmId = el.optLong("id", 0L)
            val baseId = "osm_${type}_$osmId"
            val name = tags.optString("name").ifBlank {
                tags.optString("ref").ifBlank { "OSM Kısıtlaması" }
            }

            val maxHeight = parseMeasurement(tags.optString("maxheight"))
            val maxWeight = parseMeasurement(tags.optString("maxweight"))
            val maxWidth = parseMeasurement(tags.optString("maxwidth"))
            val maxLength = parseMeasurement(tags.optString("maxlength"))
            val smoothness = tags.optString("smoothness").lowercase(Locale.ROOT)
            val surface = tags.optString("surface").lowercase(Locale.ROOT)
            val barrier = tags.optString("barrier").lowercase(Locale.ROOT)

            if (maxHeight != null) {
                result.add(
                    MapHazard(
                        id = "${baseId}_height",
                        position = position,
                        type = HazardType.LOW_CLEARANCE,
                        name = name,
                        description = String.format(Locale.US, "Gabari sınırı: %.2f m", maxHeight),
                        maxHeightMeters = maxHeight,
                        severity = 2
                    )
                )
            } else if (barrier == "height_restrictor") {
                result.add(
                    MapHazard(
                        id = "${baseId}_barrier",
                        position = position,
                        type = HazardType.LOW_CLEARANCE,
                        name = name,
                        description = "Yükseklik sınırlayıcı bariyer",
                        severity = 2
                    )
                )
            }

            if (maxWeight != null) {
                result.add(
                    MapHazard(
                        id = "${baseId}_weight",
                        position = position,
                        type = HazardType.WEIGHT_LIMIT,
                        name = name,
                        description = String.format(Locale.US, "Ağırlık sınırı: %.1f t", maxWeight),
                        maxWeightTons = maxWeight,
                        severity = 2
                    )
                )
            }

            if (maxWidth != null) {
                result.add(
                    MapHazard(
                        id = "${baseId}_width",
                        position = position,
                        type = HazardType.WIDTH_LIMIT,
                        name = name,
                        description = String.format(Locale.US, "Genişlik sınırı: %.2f m", maxWidth),
                        maxWidthMeters = maxWidth,
                        severity = 2
                    )
                )
            }

            if (maxLength != null) {
                result.add(
                    MapHazard(
                        id = "${baseId}_length",
                        position = position,
                        type = HazardType.LENGTH_LIMIT,
                        name = name,
                        description = String.format(Locale.US, "Uzunluk sınırı: %.1f m", maxLength),
                        maxLengthMeters = maxLength,
                        severity = 2
                    )
                )
            }

            val badSmoothness = smoothness in setOf("bad", "very_bad", "horrible", "very_horrible", "impassable")
            val badSurface = surface in setOf("unpaved", "gravel", "cobblestone", "dirt", "ground")
            if (badSmoothness || badSurface) {
                val parts = mutableListOf<String>()
                if (smoothness.isNotBlank()) parts.add("satıh: $smoothness")
                if (surface.isNotBlank()) parts.add("zemin: $surface")
                result.add(
                    MapHazard(
                        id = "${baseId}_surface",
                        position = position,
                        type = HazardType.LOW_GROUND,
                        name = name,
                        description = "Bozuk satıh / alçak zemin (${parts.joinToString(", ")})",
                        severity = 1
                    )
                )
            }
        }

        return result.distinctBy { it.id }
    }

    private fun readPosition(el: JSONObject): LatLng? {
        if (el.has("lat") && el.has("lon")) {
            return LatLng(el.optDouble("lat"), el.optDouble("lon"))
        }
        val center = el.optJSONObject("center") ?: return null
        return LatLng(center.optDouble("lat"), center.optDouble("lon"))
    }

    /** "3.2", "3,2 m", "12 t", "12000 kg", "3'6\"" gibi OSM ölçü değerlerini sayıya çevirir. */
    private fun parseMeasurement(raw: String): Double? {
        val text = raw.trim().lowercase(Locale.ROOT)
        if (text.isEmpty() || text == "none" || text == "default") return null
        if (text.contains("'")) {
            val feet = text.substringBefore("'").toDoubleOrNull() ?: return null
            val rest = text.substringAfter("'").replace("\"", "")
            val inches = rest.toDoubleOrNull() ?: 0.0
            val meters = feet * 0.3048 + inches * 0.0254
            return meters.takeIf { it > 0.0 }
        }
        val normalized = text.replace(',', '.')
        val match = Regex("\\d+(\\.\\d+)?").find(normalized) ?: return null
        var value = match.value.toDoubleOrNull() ?: return null
        if (normalized.contains("kg")) value /= 1000.0
        else if (normalized.contains("lb")) value *= 0.45359237
        else if (normalized.contains("cm")) value /= 100.0
        return value.takeIf { it > 0.0 }
    }
}
