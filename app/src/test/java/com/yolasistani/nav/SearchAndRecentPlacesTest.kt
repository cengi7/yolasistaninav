package com.yolasistani.nav

import com.yolasistani.nav.data.geocoding.NominatimGeocodingRepository
import com.yolasistani.nav.data.profile.RecentPlacesJson
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Adres araması URL'i (konuma göre öncelik) ve "son aramalar" kalıcı listesi testleri. */
class SearchAndRecentPlacesTest {

    @Test
    fun nominatimUrlBiasesResultsAroundUserLocation() {
        val repo = NominatimGeocodingRepository()
        val url = repo.buildSearchUrl("1121. Sokak", LatLng(41.0, 29.0))

        assertTrue(url.startsWith("https://nominatim.openstreetmap.org/search?"))
        assertTrue("Sorgu URL kodlanmalı", url.contains("q=1121.+Sokak") || url.contains("q=1121.%20Sokak"))
        assertTrue(url.contains("countrycodes=tr"))
        assertTrue("Kullanıcı konumu çevresinde viewbox olmalı", url.contains("&viewbox="))
        // bounded=1 olsaydı alan dışındaki sonuçlar tümden gizlenirdi; önceliklendirme için verilmemeli
        assertFalse(url.contains("bounded=1"))
        // viewbox Nominatim sırası: west,north,east,south = (29.0-0.4), (41.0+0.4), (29.0+0.4), (41.0-0.4)
        assertTrue(url.contains("viewbox=28.60000,41.40000,29.40000,40.60000"))

        val noLocation = repo.buildSearchUrl("Kızılay", null)
        assertFalse("Konum yokken viewbox eklenmemeli", noLocation.contains("viewbox"))
    }

    @Test
    fun recentPlacesRoundTripAndLimit() {
        val places = (1..7).map { i ->
            Place(
                id = "osm_node_$i",
                name = "$i. Sokak",
                subtitle = "Mahalle $i, İstanbul",
                position = LatLng(41.0 + i * 0.001, 29.0 + i * 0.001),
                nodeId = null
            )
        }

        var recent: List<Place> = emptyList()
        places.forEach { recent = RecentPlacesJson.updated(recent, it, limit = 5) }

        assertEquals(5, recent.size)
        assertEquals(listOf("osm_node_7", "osm_node_6", "osm_node_5", "osm_node_4", "osm_node_3"), recent.map { it.id })

        // Aynı hedef tekrar seçilirse listenin başına taşınır, kopya oluşmaz
        val moved = RecentPlacesJson.updated(recent, places[2], limit = 5)
        assertEquals(5, moved.size)
        assertEquals("osm_node_3", moved.first().id)
        assertEquals(5, moved.map { it.id }.distinct().size)

        // JSON olarak yazılıp okunduğunda aynı liste geri gelir
        val decoded = RecentPlacesJson.decode(RecentPlacesJson.encode(moved))
        assertEquals(moved, decoded)

        // Bozuk/boş veri çökertmez
        assertTrue(RecentPlacesJson.decode(null).isEmpty())
        assertTrue(RecentPlacesJson.decode("bozuk").isEmpty())
    }
}
