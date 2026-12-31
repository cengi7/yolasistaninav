package com.yolasistani.nav.domain.repository

import com.yolasistani.nav.domain.engine.ConstraintAvoidanceEngine
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapHazard
import com.yolasistani.nav.domain.model.MapStyle
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.model.RouteResult
import com.yolasistani.nav.domain.model.RoutingMode
import com.yolasistani.nav.domain.model.TrafficSpan
import com.yolasistani.nav.domain.model.ThemeMode
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import kotlinx.coroutines.flow.Flow

/** Rota hesaplama isteği: başlangıç, hedef ve araç profili. */
data class RouteRequest(
    val origin: LatLng,
    val destination: LatLng,
    val originName: String,
    val destinationName: String,
    val profile: VehicleProfile,
    val hourOfDay: Int = ConstraintAvoidanceEngine.currentHour(),
    val originNodeId: String? = null,
    val destinationNodeId: String? = null
)

/**
 * Harici rota servislerine (açık kaynak/ticari sağlayıcılar) kolayca bağlanabilecek
 * soyut rota deposu arayüzü. Demo ve canlı servis uygulamaları bu arayüzü uygular.
 */
interface RoutingRepository {
    suspend fun calculateRoutes(request: RouteRequest): RouteResult
}

/** Harita üzerindeki kısıtlama / tehlike noktalarını sağlar (Overpass veya demo verisi). */
interface HazardRepository {
    suspend fun getHazards(): List<MapHazard>
}

/** Adres / yer arama deposu (Nominatim veya demo yer listesi). [near] verilirse sonuçlar bu noktaya yakın olanlara öncelik verir. */
interface GeocodingRepository {
    suspend fun search(query: String, near: LatLng? = null): List<Place>
}

/**
 * Trafik akış verisi sağlayıcısı: rota poligonunu gerçek anlık hız / serbest akış hızı oranına göre
 * renkli parçalara böler. Veri kaynağı yapılandırılmadıysa [isConfigured] false olur ve sahte renk üretilmez.
 */
interface TrafficRepository {
    val isConfigured: Boolean
    val sourceName: String
    suspend fun getTraffic(polyline: List<LatLng>): List<TrafficSpan>
}

/** Araç profilleri ve uygulama tercihlerinin kalıcı deposu (DataStore). */
interface SettingsRepository {
    fun observeProfiles(): Flow<Map<VehicleType, VehicleProfile>>
    fun observeSelectedVehicle(): Flow<VehicleType>
    fun observeRoutingMode(): Flow<RoutingMode>
    fun observeThemeMode(): Flow<ThemeMode>
    fun observeMapStyle(): Flow<MapStyle>

    /** Kullanıcının son seçtiği hedefler (arama kutusu boşken "son aramalar" olarak gösterilir). */
    fun observeRecentPlaces(): Flow<List<Place>>

    suspend fun saveProfile(profile: VehicleProfile)
    suspend fun saveSelectedVehicle(type: VehicleType)
    suspend fun saveRoutingMode(mode: RoutingMode)
    suspend fun saveThemeMode(mode: ThemeMode)
    suspend fun saveMapStyle(style: MapStyle)
    suspend fun addRecentPlace(place: Place)
}
