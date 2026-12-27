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
import java.util.Locale

/** Çevrimdışı demo yer listesi (yalnızca demo gezinmesinde kullanılır; adres araması artık Nominatim'dir). */
class DemoGeocodingRepository : GeocodingRepository {
    override suspend fun search(query: String, near: LatLng?): List<Place> = withContext(Dispatchers.Default) {
        if (query.isBlank()) {
            DemoNetworkData.places.take(8)
        } else {
            DemoNetworkData.searchPlaces(query).ifEmpty { DemoNetworkData.places.take(4) }
        }
    }
}

/**
 * OpenStreetMap Nominatim adres arama istemcisi (Türkiye geneli).
 * [near] (kullanıcının GPS konumu) verilirse o noktanın çevresine bir "görüş alanı" (viewbox) gönderilir;
 * böylece "1121. Sokak" gibi yaygın adlar önce kullanıcının bulunduğu ilçe/ildeki karşılıklarıyla listelenir.
 */
class NominatimGeocodingRepository : GeocodingRepository {

    override suspend fun search(query: String, near: LatLng?): List<Place> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        try {
            val response = HttpClient.get(buildSearchUrl(query, near))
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

    internal fun buildSearchUrl(query: String, near: LatLng?): String = buildString {
        append(ApiConfig.NOMINATIM_BASE_URL.trimEnd('/'))
        append("/search?format=jsonv2")
        append("&q=").append(URLEncoder.encode(query, StandardCharsets.UTF_8.name()))
        append("&countrycodes=tr")
        append("&limit=10")
        append("&accept-language=tr")
        if (near != null) {
            // Kullanıcının çevresi ~±45 km: bu alandaki sonuçlar önceliklendirilir (bounded verilmez,
            // alan dışındaki gerçek sonuçlar da yine de bulunabilir).
            val south = near.lat - SEARCH_HALF_SPAN_DEG
            val north = near.lat + SEARCH_HALF_SPAN_DEG
            val west = near.lng - SEARCH_HALF_SPAN_DEG
            val east = near.lng + SEARCH_HALF_SPAN_DEG
            append("&viewbox=")
            append(String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", west, north, east, south))
        }
    }

    companion object {
        /** Aramada kullanıcı konumu etrafında önceliklendirilecek yarı açı (derece; ~40-50 km). */
        const val SEARCH_HALF_SPAN_DEG = 0.4
    }
}
