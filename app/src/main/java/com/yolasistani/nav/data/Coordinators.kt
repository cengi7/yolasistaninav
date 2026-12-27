package com.yolasistani.nav.data

import com.yolasistani.nav.data.remote.ValhallaRoutingRepository
import com.yolasistani.nav.data.routing.DemoRoutingRepository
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

/** Seçili moda göre çevrimdışı demo motoru veya canlı Valhalla motorunu çalıştırır; hata olursa demo motora düşer. */
class RoutingCoordinator(
    private val demo: DemoRoutingRepository,
    private val online: ValhallaRoutingRepository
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

/** Adres aramasını seçili moda göre Nominatim veya demo yer listesinden yapar. */
class GeocodingCoordinator(
    private val demo: GeocodingRepository,
    private val nominatim: GeocodingRepository
) {
    suspend fun search(query: String, mode: RoutingMode): List<Place> = when (mode) {
        RoutingMode.DEMO -> demo.search(query)
        RoutingMode.ONLINE -> {
            val live = runCatching { nominatim.search(query) }.getOrNull().orEmpty()
            if (live.isNotEmpty() || query.isBlank()) demo.search(query) else live
        }
    }
}
