package com.yolasistani.nav.data.geocoding

import com.yolasistani.nav.data.demo.DemoNetworkData
import com.yolasistani.nav.data.remote.ApiConfig
import com.yolasistani.nav.data.remote.HttpClient
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.model.PlaceCategory
import com.yolasistani.nav.domain.repository.GeocodingRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** Çevrimdışı demo yer listesi (yalnızca demo gezinmesinde kullanılır; adres araması Nominatim + Photon'dur). */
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
 * OpenStreetMap kullanım kuralları gereği Nominatim'e dakikada en fazla 1 istek gönderilir.
 * Tüm sorgular bu kilit üzerinden sıraya girer; bekleme sırasında iptal edilen aramalar gecikmeye yol açmaz.
 */
internal object NominatimRateLimiter {
    private const val MIN_INTERVAL_MS = 1_100L
    private val mutex = Mutex()
    private var lastRequestAt = 0L

    suspend fun acquire() {
        mutex.withLock {
            val waitMs = MIN_INTERVAL_MS - (System.currentTimeMillis() - lastRequestAt)
            if (waitMs > 0) delay(waitMs)
            lastRequestAt = System.currentTimeMillis()
        }
    }
}

/**
 * OpenStreetMap Nominatim adres arama istemcisi (Türkiye geneli).
 * [near] (kullanıcının GPS konumu) verilirse o noktanın çevresine bir "görüş alanı" (viewbox) gönderilir;
 * böylece "1121. Sokak" gibi yaygın adlar önce kullanıcının bulunduğu ilçe/ildeki karşılıklarıyla listelenir.
 * Sonuçlar OSM türüne göre kategorilenir (kafe, plaza/şirket, sokak, ilçe…).
 */
class NominatimGeocodingRepository : GeocodingRepository {

    override suspend fun search(query: String, near: LatLng?): List<Place> = withContext(Dispatchers.IO) {
        val prepared = SearchQueryNormalizer.prepare(query)
        if (prepared.isBlank()) return@withContext emptyList()
        val first = queryOnce(prepared, near)
        val original = query.trim().replace(Regex("\\s+"), " ")
        // Kısaltmalar açılarak arandı (örn. "kıble sk" → "kıble Sokak"); sonuç azsa özgün yazımla bir kez daha dene
        if (first.size >= MIN_RESULTS_BEFORE_FALLBACK || original.equals(prepared, ignoreCase = true)) {
            return@withContext first
        }
        val second = queryOnce(original, near)
        first + second.filter { candidate -> first.none { it.id == candidate.id } }
    }

    private suspend fun queryOnce(query: String, near: LatLng?): List<Place> {
        return try {
            NominatimRateLimiter.acquire()
            val response = HttpClient.get(buildSearchUrl(query, near), timeoutMs = ApiConfig.SEARCH_TIMEOUT_MS)
            if (response.code !in 200..299) emptyList() else parseResponse(response.body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Nominatim `format=jsonv2` yanıt dizisini [Place] listesine çevirir. */
    internal fun parseResponse(body: String): List<Place> {
        val array = JSONArray(body)
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            val lat = obj.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
            val lon = obj.optString("lon").toDoubleOrNull() ?: return@mapNotNull null
            val display = obj.optString("display_name")
            val name = obj.optString("name").ifBlank { display.substringBefore(",") }
            if (name.isBlank()) return@mapNotNull null
            val categoryKey = obj.optString("category").ifBlank { obj.optString("class") }
            val categoryValue = obj.optString("type")
            var category = PlaceCategory.fromOsm(categoryKey, categoryValue)
            val address = obj.optJSONObject("address")
            if (category == null && address != null) {
                if (address.optString("house_number").isNotBlank() || address.optString("road").isNotBlank()) {
                    category = PlaceCategory.ADDRESS
                }
            }
            Place(
                id = "osm_${obj.optString("osm_type")}_${obj.optString("osm_id")}",
                name = name,
                subtitle = display,
                position = LatLng(lat, lon),
                nodeId = null,
                category = category
            )
        }
    }

    internal fun buildSearchUrl(query: String, near: LatLng?): String = buildString {
        append(ApiConfig.NOMINATIM_BASE_URL.trimEnd('/'))
        append("/search?format=jsonv2")
        append("&q=").append(URLEncoder.encode(query, StandardCharsets.UTF_8.name()))
        append("&countrycodes=tr")
        append("&limit=10")
        append("&accept-language=tr")
        append("&addressdetails=1")
        append("&extratags=1")
        append("&dedupe=1")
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

        /** İlk sorgu bu kadar sonuç getirmezse sorgunun özgün yazımıyla ikinci bir deneme yapılır. */
        const val MIN_RESULTS_BEFORE_FALLBACK = 3
    }
}

/**
 * Photon (komoot) arama istemcisi: OpenStreetMap verisinde yazarken tamamlama ve işletme/POI araması
 * (kafe, restoran, plaza, şirket, market, otel, eczane…) için tasarlanmış ücretsiz bir coğrafi kodlayıcıdır.
 * Türkiye dışındaki sonuçlar ayıklanır; [near] verilirse sonuçlar o konuma yakın olanlara öncelik verir.
 */
class PhotonGeocodingRepository : GeocodingRepository {

    override suspend fun search(query: String, near: LatLng?): List<Place> = withContext(Dispatchers.IO) {
        val prepared = SearchQueryNormalizer.prepare(query)
        if (prepared.isBlank()) return@withContext emptyList()
        try {
            val response = HttpClient.get(buildSearchUrl(prepared, near), timeoutMs = ApiConfig.SEARCH_TIMEOUT_MS)
            if (response.code !in 200..299) emptyList() else parseResponse(response.body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    internal fun buildSearchUrl(query: String, near: LatLng?): String = buildString {
        append(ApiConfig.PHOTON_BASE_URL.trimEnd('/'))
        append("/api/?q=").append(URLEncoder.encode(query, StandardCharsets.UTF_8.name()))
        append("&limit=").append(SEARCH_LIMIT)
        if (near != null) {
            append("&lat=").append(String.format(Locale.US, "%.5f", near.lat))
            append("&lon=").append(String.format(Locale.US, "%.5f", near.lng))
            append("&zoom=").append(BIAS_ZOOM)
        }
    }

    /** Photon GeoJSON (FeatureCollection) yanıtını [Place] listesine çevirir. */
    internal fun parseResponse(body: String): List<Place> {
        val features = JSONObject(body).optJSONArray("features") ?: return emptyList()
        return (0 until features.length()).mapNotNull { i ->
            val feature = features.optJSONObject(i) ?: return@mapNotNull null
            val props = feature.optJSONObject("properties") ?: return@mapNotNull null
            val countryCode = props.optString("countrycode")
            if (countryCode.isNotBlank() && !countryCode.equals("TR", ignoreCase = true)) return@mapNotNull null
            val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            if (coords.length() < 2) return@mapNotNull null
            val lon = coords.optDouble(0, Double.NaN)
            val lat = coords.optDouble(1, Double.NaN)
            if (lat.isNaN() || lon.isNaN()) return@mapNotNull null

            val street = props.optString("street")
            val houseNumber = props.optString("housenumber")
            val district = props.optString("district")
            val city = props.optString("city")
            val state = props.optString("state")
            val streetLine = listOf(houseNumber, street).filter { it.isNotBlank() }.joinToString(" ")
            val name = props.optString("name").ifBlank { streetLine.ifBlank { city } }
            if (name.isBlank()) return@mapNotNull null

            val osmType = when (props.optString("osm_type").uppercase(Locale.US)) {
                "N" -> "node"
                "W" -> "way"
                "R" -> "relation"
                else -> props.optString("osm_type").lowercase(Locale.US)
            }
            var category = PlaceCategory.fromOsm(props.optString("osm_key"), props.optString("osm_value"))
            if (category == null && houseNumber.isNotBlank()) category = PlaceCategory.ADDRESS

            val subtitleParts = mutableListOf<String>()
            if (streetLine.isNotBlank() && !streetLine.equals(name, ignoreCase = true)) subtitleParts.add(streetLine)
            listOf(district, city, state).forEach { part ->
                if (part.isNotBlank() &&
                    !part.equals(name, ignoreCase = true) &&
                    subtitleParts.none { it.equals(part, ignoreCase = true) }
                ) {
                    subtitleParts.add(part)
                }
            }

            Place(
                id = "osm_${osmType}_${props.optString("osm_id")}",
                name = name,
                subtitle = subtitleParts.joinToString(", "),
                position = LatLng(lat, lon),
                nodeId = null,
                category = category
            )
        }
    }

    companion object {
        const val SEARCH_LIMIT = 10

        /** Konum önceliği (location bias) için Photon zoom seviyesi: 12-14 arası ~ilçe/şehir çapına denk gelir. */
        const val BIAS_ZOOM = 13
    }
}

/**
 * Akıllı adres ve yer arama: Photon (yazarken tamamlama + işletme/POI) ile Nominatim (adres) sonuçlarını
 * paralel olarak alır, tek listede puanlayıp kopyaları ayıklar.
 *
 * Çok kelimeli sorguda ilk tur zayıf kalırsa (örn. "ataşehir fortis", "kadıköy kıble sokak") ilk/son kelime
 * il/ilçe/mahalle çıpası olarak çözülür ve kalan kelimeler o bölgenin çevresinde aranır. Böylece
 * "mahalle + işletme adı" ya da "ilçe + sokak" yazımları da doğru sonuca götürür.
 */
class SmartGeocodingRepository(
    private val photon: GeocodingRepository,
    private val nominatim: GeocodingRepository
) : GeocodingRepository {

    override suspend fun search(query: String, near: LatLng?): List<Place> = withContext(Dispatchers.IO) {
        val prepared = SearchQueryNormalizer.prepare(query)
        if (prepared.isBlank()) return@withContext emptyList()

        val rankedFirst = SearchRanker.rank(prepared, near, searchBoth(prepared, near), limit = MAX_RESULTS)
        if (SearchRanker.hasStrongMatch(prepared, rankedFirst)) return@withContext rankedFirst

        val anchored = anchorPass(prepared, near)
        if (anchored.isEmpty()) return@withContext rankedFirst

        // Çıpa turu sonuçları önde; ilk turdan yalnızca farklı yerler yedek olarak eklenir
        SearchRanker.distinctPlaces(anchored + rankedFirst).take(MAX_RESULTS)
    }

    /** İki servisi paralel çağırır; Nominatim sonuçları önce gelir (daha zengin adres açıklaması). */
    private suspend fun searchBoth(query: String, near: LatLng?): List<Place> = coroutineScope {
        val photonDeferred = async { safeSearch(photon, query, near) }
        val nominatimDeferred = async { safeSearch(nominatim, query, near) }
        val photonResults = photonDeferred.await()
        val nominatimResults = nominatimDeferred.await()
        nominatimResults + photonResults
    }

    private suspend fun safeSearch(repository: GeocodingRepository, query: String, near: LatLng?): List<Place> {
        return try {
            repository.search(query, near)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Sorgunun ilk veya son kelimesi bir il/ilçe/mahalle ise onu çıpa alır, kalan kelimeleri
     * çıpanın çevresinde arar. Çıpa bulunamazsa boş liste döner (ilk tur sonuçları kullanılır).
     */
    private suspend fun anchorPass(prepared: String, near: LatLng?): List<Place> {
        val tokens = prepared.split(' ').filter { it.isNotBlank() }
        if (tokens.size < 2) return emptyList()
        for (index in listOf(0, tokens.lastIndex).distinct()) {
            val anchorToken = tokens[index]
            val foldedAnchor = SearchQueryNormalizer.stripLocativeSuffix(SearchQueryNormalizer.fold(anchorToken))
            if (foldedAnchor.length < 3) continue
            val anchorCandidates = safeSearch(photon, SearchQueryNormalizer.prepare(anchorToken), near)
            val anchor = anchorCandidates.firstOrNull { place ->
                place.category == PlaceCategory.AREA && SearchRanker.nameMatches(foldedAnchor, place.name)
            } ?: continue
            val restQuery = tokens.filterIndexed { i, _ -> i != index }.joinToString(" ")
            val restResults = searchBoth(restQuery, anchor.position)
            if (restResults.isEmpty()) continue
            val ranked = SearchRanker.rank(
                query = restQuery,
                near = near,
                candidates = restResults,
                areaAnchor = anchor.position,
                limit = MAX_RESULTS
            )
            if (ranked.isNotEmpty()) return ranked
        }
        return emptyList()
    }

    companion object {
        const val MAX_RESULTS = 8
    }
}
