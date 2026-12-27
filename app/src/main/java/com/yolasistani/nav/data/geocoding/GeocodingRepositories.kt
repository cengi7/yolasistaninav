package com.yolasistani.nav.data.geocoding

import com.yolasistani.nav.data.demo.DemoNetworkData
import com.yolasistani.nav.data.remote.ApiConfig
import com.yolasistani.nav.data.remote.HttpClient
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.repository.GeocodingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Çevrimdışı demo yer araması: İstanbul semtleri ve önemli noktalar. */
class DemoGeocodingRepository : GeocodingRepository {
    override suspend fun search(query: String): List<Place> = withContext(Dispatchers.Default) {
        if (query.isBlank()) {
            DemoNetworkData.places.take(8)
        } else {
            DemoNetworkData.searchPlaces(query).ifEmpty { DemoNetworkData.places.take(4) }
        }
    }
}

/** OpenStreetMap Nominatim adres arama istemcisi (İstanbul sınırları içinde). */
class NominatimGeocodingRepository : GeocodingRepository {

    override suspend fun search(query: String): List<Place> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        try {
            val url = buildString {
                append(ApiConfig.NOMINATIM_BASE_URL.trimEnd('/'))
                append("/search?format=jsonv2")
                append("&q=").append(URLEncoder.encode(query, StandardCharsets.UTF_8.name()))
                append("&countrycodes=tr")
                append("&limit=8")
                append("&accept-language=tr")
                append("&viewbox=")
                append(ApiConfig.ISTANBUL_WEST).append(',')
                append(ApiConfig.ISTANBUL_NORTH).append(',')
                append(ApiConfig.ISTANBUL_EAST).append(',')
                append(ApiConfig.ISTANBUL_SOUTH)
                append("&bounded=1")
            }
            val response = HttpClient.get(url)
            if (response.code !in 200..299) return@withContext emptyList()
            val array = JSONArray(response.body)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val lat = obj.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
                val lon = obj.optString("lon").toDoubleOrNull() ?: return@mapNotNull null
                val display = obj.optString("display_name")
                val name = obj.optString("name").ifBlank { display.substringBefore(",") }
                Place(
                    id = "osm_${obj.optString("osm_type")}_${obj.optString("osm_id")}",
                    name = name,
                    subtitle = display,
                    position = LatLng(lat, lon),
                    nodeId = null
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
