package com.yolasistani.nav

import com.yolasistani.nav.data.remote.LiveRoutingRepository
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapStyle
import com.yolasistani.nav.domain.model.resolveMapStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Harita stili çözümü ve alternatif rota kopya tespiti testleri. */
class MapStyleAndOverlapTest {

    @Test
    fun autoMapStyleFollowsDayNightTheme() {
        assertEquals(MapStyle.STANDARD, resolveMapStyle(MapStyle.AUTO, darkTheme = false))
        assertEquals(MapStyle.NIGHT, resolveMapStyle(MapStyle.AUTO, darkTheme = true))
        // Kullanıcı elle seçtiyse tema ne olursa olsun o stil kullanılır
        assertEquals(MapStyle.SATELLITE, resolveMapStyle(MapStyle.SATELLITE, darkTheme = true))
        assertEquals(MapStyle.LIGHT, resolveMapStyle(MapStyle.LIGHT, darkTheme = true))
        assertEquals(MapStyle.TERRAIN, resolveMapStyle(MapStyle.TERRAIN, darkTheme = false))
    }

    @Test
    fun overlapFractionDetectsNearIdenticalAlternatives() {
        val repo = LiveRoutingRepository()
        val a = (0..40).map { i -> LatLng(41.0 + i * 0.001, 28.95) }
        // ~8 m yana kaymış kopya: tamamı örtüşür
        val same = a.map { LatLng(it.lat, it.lng + 0.0001) }
        assertEquals(1.0, repo.routeOverlapFraction(same, a), 0.01)

        // Orta bölümü ~1,6 km farklı gerçek alternatif: %80'in altında örtüşmeli
        val different = (0..40).map { i ->
            LatLng(41.0 + i * 0.001, 28.95 + if (i in 15..25) 0.02 else 0.0)
        }
        assertTrue(repo.routeOverlapFraction(different, a) < 0.8)
    }
}
