package com.yolasistani.nav.data

import com.yolasistani.nav.data.remote.LiveRoutingRepository
import com.yolasistani.nav.data.routing.DemoRoutingRepository
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapHazard
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.model.RouteResult
import com.yolasistani.nav.domain.model.RouteSource
import com.yolasistani.nav.domain.model.RoutingMode
import com.yolasistani.nav.domain.repository.GeocodingRepository
import com.yolasistani.nav.domain.repository.HazardRepository
import com.yolasistani.nav.domain.repository.RouteRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Seçili moda göre çevrimdışı demo motorunu veya canlı rota servisini çalıştırır; hata olursa demo motora düşer. */
class RoutingCoordinator(
    private val demo: DemoRoutingRepository,
    private val online: LiveRoutingRepository
) {
    suspend fun calculateRoutes(request: RouteRequest, mode: RoutingMode): RouteResult = withContext(Dispatchers.Default) {
        when (mode) {
            RoutingMode.DEMO -> demo.calculateRoutes(request)
            RoutingMode.ONLINE -> {
                val live = online.calculateRoutes(request)
                if (live.options.isNotEmpty()) {
                    live
                } else {
                    val fallback = demo.calculateRoutes(request)
                    val reason = live.notice ?: "Canlı rota servisine ulaşılamadı."
                    if (fallback.options.isEmpty()) {
                        // Demo motoru da rota bulamadıysa (ör. konum demo ağı dışında) yanıltıcı
                        // "demo ile hesaplandı" ifadesi eklemeden iki nedeni birlikte bildir.
                        fallback.copy(notice = listOfNotNull(reason, fallback.notice).joinToString(" "))
                    } else {
                        fallback.copy(
                            notice = listOfNotNull(reason, "Demo rota motoru ile güvenli rota hesaplandı.", fallback.notice)
                                .joinToString(" ")
                        )
                    }
                }
            }
        }
    }
}

/** Seçili moda göre OSM Overpass kısıtlamalarını veya demo tehlike noktalarını getirir. */
class HazardCoordinator(
    private val demo: HazardRepository,
    private val overpass: HazardRepository
) {
    suspend fun getHazards(mode: RoutingMode): List<MapHazard> = when (mode) {
        RoutingMode.DEMO -> demo.getHazards()
        RoutingMode.ONLINE -> runCatching { overpass.getHazards() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: demo.getHazards()
    }
}

/**
 * Adres ve yer araması: her zaman gerçek OpenStreetMap sonuçları döner (Photon + Nominatim birleşimi).
 * Kullanıcının konumu ([near]) varsa sonuçlar o çevreye öncelik verir. Koda gömülü demo yer listesi
 * (Taksim, Eminönü vb.) aramada artık kullanılmaz; internet yoksa boş liste döner.
 */
class GeocodingCoordinator(
    @Suppress("unused") private val demo: GeocodingRepository,
    private val smart: GeocodingRepository
) {
    suspend fun search(query: String, near: LatLng?): List<Place> {
        if (query.isBlank()) return emptyList()
        return try {
            smart.search(query, near)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }
}
