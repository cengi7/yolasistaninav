package com.yolasistani.nav

import com.yolasistani.nav.data.geocoding.NominatimGeocodingRepository
import com.yolasistani.nav.data.geocoding.PhotonGeocodingRepository
import com.yolasistani.nav.data.geocoding.SearchQueryNormalizer
import com.yolasistani.nav.data.geocoding.SearchRanker
import com.yolasistani.nav.data.geocoding.SmartGeocodingRepository
import com.yolasistani.nav.data.profile.RecentPlacesJson
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.model.PlaceCategory
import com.yolasistani.nav.domain.repository.GeocodingRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Akıllı adres/yer arama testleri: Türkçe normalizasyon, kısaltma açma, Nominatim/Photon yanıt çözümleme,
 * puanlama/sıralama, yazım hatası toleransı ve "ilçe + işletme adı" çıpalı ikinci arama turu.
 */
class GeocodingSearchTest {

    // ------------------------------------------------------------------
    // Sorgu normalizasyonu
    // ------------------------------------------------------------------

    @Test
    fun preparesQueryWithTurkishCaseAndAbbreviations() {
        assertEquals("kıble Sokak no:5", SearchQueryNormalizer.prepare("  kıble   sk.  no:5 "))
        assertEquals("bağdat Caddesi", SearchQueryNormalizer.prepare("bağdat cd."))
        assertEquals("cumhuriyet Bulvarı", SearchQueryNormalizer.prepare("cumhuriyet blv"))
        assertEquals("Atatürk Mahallesi", SearchQueryNormalizer.prepare("Atatürk mh."))
        assertEquals("", SearchQueryNormalizer.prepare("   "))
        // Kısaltma olmayan kelimeler olduğu gibi korunur
        assertEquals("Ataşehir Fortis", SearchQueryNormalizer.prepare("Ataşehir Fortis"))
    }

    @Test
    fun foldsTurkishCharactersAndDropsLocativeSuffixes() {
        assertEquals("atasehir", SearchQueryNormalizer.fold("ATAŞEHİR"))
        assertEquals("kible sokak", SearchQueryNormalizer.fold("Kıble Sokak"))
        assertEquals("kadikoy", SearchQueryNormalizer.fold("Kadıköy"))
        // Kesme işareti kelimeyi bölmez, ek soyulur
        assertEquals(listOf("atasehir", "kible", "sokak"), SearchQueryNormalizer.tokens("Ataşehir'de Kıble Sokak"))
        assertEquals(listOf("kadikoy"), SearchQueryNormalizer.tokens("Kadıköydeki"))
        // Kısa kelimeler ek soyulurken bozulmaz
        assertEquals("plaza", SearchQueryNormalizer.stripLocativeSuffix("plaza"))
        assertEquals("ankara", SearchQueryNormalizer.stripLocativeSuffix("ankara"))
        // Adres türü kelimeler ayırt edici sayılmaz
        assertEquals(listOf("kible"), SearchQueryNormalizer.significantTokens("Kıble Sokak"))
        assertEquals(listOf("1121"), SearchQueryNormalizer.significantTokens("1121. Sokak"))
    }

    // ------------------------------------------------------------------
    // URL ve yanıt çözümleme
    // ------------------------------------------------------------------

    @Test
    fun photonUrlBiasesAroundUserLocation() {
        val repo = PhotonGeocodingRepository()
        val url = repo.buildSearchUrl("kıble sokak", LatLng(41.0, 29.05))
        assertTrue(url.startsWith("https://photon.komoot.io/api/?"))
        assertTrue(url.contains("q=k%C4%B1ble+sokak"))
        assertTrue(url.contains("&limit=10"))
        assertTrue(url.contains("&lat=41.00000"))
        assertTrue(url.contains("&lon=29.05000"))
        assertTrue(url.contains("&zoom=13"))

        val noLocation = repo.buildSearchUrl("kıble sokak", null)
        assertFalse(noLocation.contains("lat="))
        assertFalse(noLocation.contains("zoom="))
    }

    @Test
    fun parsesNominatimBusinessAndAddressResults() {
        val body = """
            [
              {"place_id": 1, "osm_type": "node", "osm_id": 555, "lat": "40.9928", "lon": "29.1245",
               "category": "amenity", "type": "cafe", "name": "Kıble Kahve",
               "display_name": "Kıble Kahve, Barbaros Mahallesi, Ataşehir, İstanbul, Türkiye",
               "address": {"amenity": "Kıble Kahve", "road": "Kıble Sokak", "house_number": "5",
                           "suburb": "Barbaros Mahallesi", "town": "Ataşehir", "city": "İstanbul"}},
              {"place_id": 2, "osm_type": "way", "osm_id": 777, "lat": "40.9901", "lon": "29.1200",
               "category": "highway", "type": "residential", "name": "Kıble Sokak",
               "display_name": "Kıble Sokak, Ataşehir, İstanbul, Türkiye"},
              {"place_id": 3, "osm_type": "relation", "osm_id": 42, "lat": "40.9890", "lon": "29.1270",
               "category": "place", "type": "suburb", "name": "Ataşehir",
               "display_name": "Ataşehir, İstanbul, Türkiye"}
            ]
        """.trimIndent()

        val places = NominatimGeocodingRepository().parseResponse(body)
        assertEquals(3, places.size)

        val cafe = places[0]
        assertEquals("osm_node_555", cafe.id)
        assertEquals("Kıble Kahve", cafe.name)
        assertEquals(PlaceCategory.CAFE, cafe.category)
        assertEquals(LatLng(40.9928, 29.1245), cafe.position)
        assertTrue(cafe.subtitle.contains("Barbaros Mahallesi"))

        val street = places[1]
        assertEquals("osm_way_777", street.id)
        assertEquals(PlaceCategory.ADDRESS, street.category)

        val area = places[2]
        assertEquals(PlaceCategory.AREA, area.category)
    }

    @Test
    fun parsesPhotonGeoJsonAndFiltersNonTurkeyResults() {
        val body = """
            {
              "type": "FeatureCollection",
              "features": [
                {"type": "Feature",
                 "properties": {"osm_type": "N", "osm_id": 8746248625, "osm_key": "amenity", "osm_value": "cafe",
                                "name": "Kıble Kahve", "street": "Kıble Sokak", "housenumber": "5",
                                "district": "Barbaros", "city": "Ataşehir", "state": "İstanbul", "countrycode": "TR"},
                 "geometry": {"type": "Point", "coordinates": [29.1245, 40.9928]}},
                {"type": "Feature",
                 "properties": {"osm_type": "W", "osm_id": 21, "osm_key": "highway", "osm_value": "bus_stop",
                                "name": "Kıble Sokak", "street": "Çetin Caddesi", "district": "Şerifali",
                                "city": "Ümraniye", "state": "İstanbul", "countrycode": "TR"},
                 "geometry": {"type": "Point", "coordinates": [29.1399556, 40.9986763]}},
                {"type": "Feature",
                 "properties": {"osm_type": "R", "osm_id": 9, "osm_key": "place", "osm_value": "suburb",
                                "name": "Ataşehir", "city": "İstanbul", "state": "İstanbul", "countrycode": "TR"},
                 "geometry": {"type": "Point", "coordinates": [29.126, 40.992]}},
                {"type": "Feature",
                 "properties": {"osm_type": "W", "osm_id": 31, "osm_key": "shop", "osm_value": "mall",
                                "name": "Ata & Brück", "city": "Ehringshausen", "countrycode": "DE"},
                 "geometry": {"type": "Point", "coordinates": [8.38, 50.59]}}
              ]
            }
        """.trimIndent()

        val places = PhotonGeocodingRepository().parseResponse(body)
        assertEquals("Türkiye dışı sonuç (DE) ayıklanmalı", 3, places.size)

        val cafe = places[0]
        assertEquals("osm_node_8746248625", cafe.id)
        assertEquals("Kıble Kahve", cafe.name)
        assertEquals(PlaceCategory.CAFE, cafe.category)
        assertEquals(LatLng(40.9928, 29.1245), cafe.position)
        assertEquals("5 Kıble Sokak, Barbaros, Ataşehir, İstanbul", cafe.subtitle)

        val stop = places[1]
        assertEquals("osm_way_21", stop.id)
        assertEquals(PlaceCategory.TRANSPORT, stop.category)
        assertEquals("Çetin Caddesi, Şerifali, Ümraniye, İstanbul", stop.subtitle)

        val area = places[2]
        assertEquals("osm_relation_9", area.id)
        assertEquals(PlaceCategory.AREA, area.category)
        assertEquals("İstanbul", area.subtitle)
    }

    // ------------------------------------------------------------------
    // Puanlama ve sıralama
    // ------------------------------------------------------------------

    private fun place(
        id: String,
        name: String,
        lat: Double,
        lng: Double,
        category: PlaceCategory? = null,
        subtitle: String = ""
    ) = Place(id = id, name = name, subtitle = subtitle, position = LatLng(lat, lng), category = category)

    @Test
    fun ranksCloserStreetAheadOfBusStopAndFarStreets() {
        val near = LatLng(40.99, 29.03) // Kadıköy
        val candidates = listOf(
            place("a", "Kıble Sokak", 40.9986, 29.1400, PlaceCategory.TRANSPORT, "Çetin Caddesi, Şerifali, Ümraniye, İstanbul"),
            place("b", "Kıble Sokak", 40.7961, 29.3703, PlaceCategory.ADDRESS, "Emek, Darıca, Kocaeli"),
            place("c", "Kıble Sokak", 41.0009, 39.7108, PlaceCategory.ADDRESS, "Erdoğdu, Ortahisar, Trabzon")
        )

        // Türkçe karakter yazmadan arama da aynı sonucu vermeli ("kible sokak")
        val ranked = SearchRanker.rank("kible sokak", near, candidates)

        assertEquals("Aynı adlı sokaklar arasında en yakın ilçedeki (Darıca) önde olmalı", "b", ranked[0].id)
        assertEquals("Otobüs durağı (TRANSPORT), sokak aramasında cadde sokakların gerisine düşmeli", "a", ranked[1].id)
        assertEquals("En uzak il aynı adlı olsa da sonda", "c", ranked[2].id)
    }

    @Test
    fun ranksBusinessWithMatchingKeywordsFirst() {
        val near = LatLng(40.992, 29.124) // Ataşehir
        val candidates = listOf(
            place("de", "Ata & Brück", 50.59, 8.38, PlaceCategory.SHOP, "Wetzlarer Straße, Ehringshausen"),
            place("kadikoy", "Fortis Sinanlı", 40.9929, 29.0479, PlaceCategory.OTHER, "Fikirtepe Mahallesi, Kadıköy, İstanbul"),
            place("atasehir", "Fortis Plaza", 40.9950, 29.1300, PlaceCategory.COMPANY, "Atatürk Mahallesi, Ataşehir, İstanbul"),
            place("unrelated", "Kıble Kahve", 40.9930, 29.1250, PlaceCategory.CAFE, "Barbaros Mahallesi, Ataşehir, İstanbul")
        )

        val ranked = SearchRanker.rank("ataşehir fortis", near, candidates)

        assertEquals("Ataşehir'deki Fortis Plaza ilk sırada olmalı", "atasehir", ranked[0].id)
        assertEquals("Yurt dışı alakasız sonuç sonda kalmalı", "de", ranked.last().id)
    }

    @Test
    fun fuzzyMatchingToleratesTyposAndPrefixes() {
        assertEquals(1.0, SearchRanker.tokenSimilarity("kible", "kible"), 1e-6)
        assertTrue("Yazarken önek eşleşmesi", SearchRanker.tokenSimilarity("kib", "kible") >= 0.9)
        assertTrue("Ek yazılmış kelime", SearchRanker.tokenSimilarity("fortiseven", "fortis") >= 0.85)
        val typo = SearchRanker.tokenSimilarity("kibke", "kible")
        assertTrue("Tek harf hatası toleransı ($typo)", typo in 0.72..0.85)
        // Tamamen alakasız kelimeler eşleşmemeli
        assertTrue(SearchRanker.tokenSimilarity("atasehir", "ata") < 0.5)

        val near = LatLng(41.0, 29.0)
        val ranked = SearchRanker.rank(
            "kibke sokak",
            near,
            listOf(
                place("x", "Bahçe Sokak", 40.999, 29.001, PlaceCategory.ADDRESS),
                place("y", "Kıble Sokak", 40.998, 29.002, PlaceCategory.ADDRESS)
            )
        )
        assertEquals("Yazım hatalı sorgu doğru sokağı yine ilk sıraya getirmeli", "y", ranked[0].id)
    }

    @Test
    fun strongMatchDetectionAndDuplicateMerging() {
        val sorted = listOf(place("p1", "Kıble Sokak", 40.998, 29.14, PlaceCategory.ADDRESS, "Ümraniye, İstanbul"))
        assertTrue(SearchRanker.hasStrongMatch("kıble sokak", sorted))
        assertFalse(SearchRanker.hasStrongMatch("ataşehir fortis", sorted))
        assertFalse("Sonuç yoksa güçlü eşleşme yok", SearchRanker.hasStrongMatch("kıble sokak", emptyList()))

        // Aynı OSM kimliği ya da aynı ad + 150 m içindeki nokta tekilleştirilir
        val merged = SearchRanker.distinctPlaces(
            listOf(
                place("osm_way_1", "Kıble Sokak", 40.998, 29.140, PlaceCategory.ADDRESS, "Ümraniye, İstanbul"),
                place("osm_way_1", "Kıble Sokak", 40.998, 29.140, PlaceCategory.ADDRESS, "Ümraniye, İstanbul"),
                place("farkli_kimlik", "Kıble Sokak", 40.9981, 29.1401, PlaceCategory.ADDRESS, "Ümraniye, İstanbul"),
                place("baska", "Kıble Sokak", 40.796, 29.370, PlaceCategory.ADDRESS, "Darıca, Kocaeli")
            )
        )
        assertEquals(2, merged.size)
        assertEquals("osm_way_1", merged[0].id)
    }

    // ------------------------------------------------------------------
    // Akıllı arama: ilçe çıpalı ikinci tur
    // ------------------------------------------------------------------

    private class FakeGeocodingRepository(
        private val handler: (String, LatLng?) -> List<Place>
    ) : GeocodingRepository {
        val calls = mutableListOf<Pair<String, LatLng?>>()
        override suspend fun search(query: String, near: LatLng?): List<Place> {
            calls.add(query to near)
            return handler(query, near)
        }
    }

    @Test
    fun smartSearchUsesDistrictAsAnchorForBusinessQueries() = runBlocking {
        val ataşehir = place("osm_relation_1", "Ataşehir", 40.992, 29.124, PlaceCategory.AREA, "İstanbul")
        val fortisPlaza = place("osm_way_10", "Fortis Plaza", 40.9950, 29.1300, PlaceCategory.COMPANY, "Atatürk Mahallesi, Ataşehir, İstanbul")
        val fortisSinanli = place("osm_way_11", "Fortis Sinanlı", 40.9929, 29.0479, PlaceCategory.OTHER, "Fikirtepe Mahallesi, Kadıköy, İstanbul")
        val junk = place("osm_way_99", "Ata & Brück", 50.59, 8.38, PlaceCategory.SHOP, "Wetzlarer Straße, Ehringshausen")

        val photon = FakeGeocodingRepository { query, _ ->
            when (query.lowercase()) {
                "ataşehir fortis" -> listOf(junk)
                "ataşehir" -> listOf(ataşehir)
                "fortis" -> listOf(fortisSinanli, fortisPlaza)
                else -> emptyList()
            }
        }
        val nominatim = FakeGeocodingRepository { query, _ ->
            if (query.equals("fortis", ignoreCase = true)) listOf(fortisSinanli) else emptyList()
        }
        val smart = SmartGeocodingRepository(photon, nominatim)
        val userNearKadikoy = LatLng(40.990, 29.030)

        val results = smart.search("ataşehir fortis", userNearKadikoy)

        assertTrue(results.isNotEmpty())
        assertEquals("Çıpa turunda Ataşehir'e yakın Fortis Plaza ilk sırada olmalı", "Fortis Plaza", results.first().name)
        // İkinci tur gerçekten Ataşehir merkezi çevresinde aranmış olmalı
        val anchoredCall = photon.calls.firstOrNull { it.first.equals("fortis", ignoreCase = true) }
        assertNotNull("'fortis' Ataşehir çıpasıyla aranmalı", anchoredCall)
        assertEquals(ataşehir.position, anchoredCall!!.second)
        // İlk turun alakasız sonucu (Almanya) listenin başına geçmemeli
        assertTrue(results.indexOfFirst { it.id == "osm_way_99" } > 0)
    }

    @Test
    fun smartSearchSkipsAnchorPassWhenFirstPassIsStrong() = runBlocking {
        val kible = place("osm_way_777", "Kıble Sokak", 40.9901, 29.1200, PlaceCategory.ADDRESS, "Ataşehir, İstanbul")
        val photon = FakeGeocodingRepository { query, _ ->
            if (query.equals("kıble Sokak", ignoreCase = true)) listOf(kible) else emptyList()
        }
        val nominatim = FakeGeocodingRepository { _, _ -> emptyList() }
        val smart = SmartGeocodingRepository(photon, nominatim)

        val results = smart.search("kıble sk", LatLng(40.99, 29.12))

        assertEquals(1, results.size)
        assertEquals("Kıble Sokak", results.first().name)
        // Güçlü eşleşme varken başka bir kelime için ek arama yapılmamalı
        assertEquals(listOf("kıble Sokak"), photon.calls.map { it.first }.distinct())
    }

    @Test
    fun recentPlacesJsonKeepsCategory() {
        val cafe = Place(
            id = "osm_node_555",
            name = "Kıble Kahve",
            subtitle = "Barbaros Mahallesi, Ataşehir, İstanbul",
            position = LatLng(40.9928, 29.1245),
            nodeId = null,
            category = PlaceCategory.CAFE
        )
        val decoded = RecentPlacesJson.decode(RecentPlacesJson.encode(listOf(cafe)))
        assertEquals(listOf(cafe), decoded)
    }
}
