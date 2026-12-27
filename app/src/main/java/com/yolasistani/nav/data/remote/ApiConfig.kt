package com.yolasistani.nav.data.remote

import com.yolasistani.nav.BuildConfig

/**
 * Harici harita/rota servislerinin adresleri ve anahtarları.
 *
 * Varsayılan değerler API anahtarı gerektirmeyen ücretsiz topluluk sunucularıdır.
 * Kendi sunucunuzu veya ticari bir sağlayıcıyı kullanmak için yalnızca bu dosyayı güncellemeniz yeterlidir.
 */
object ApiConfig {

    /** Canlı rota servisi adresi (OpenStreetMap tabanlı açık kaynak servis; kendi sunucunuz için değiştirilebilir). */
    const val ROUTING_BASE_URL: String = "https://valhalla1.openstreetmap.de"

    /** Rota sunucunuz API anahtarı istiyorsa buraya yazın (boşsa gönderilmez; X-API-Key başlığı eklenir). */
    const val ROUTING_API_KEY: String = ""

    /** OpenStreetMap Overpass kısıtlama sorgusu için adres. */
    const val OVERPASS_URL: String = "https://overpass-api.de/api/interpreter"

    /** OpenStreetMap Nominatim adres arama adresi. */
    const val NOMINATIM_BASE_URL: String = "https://nominatim.openstreetmap.org"

    /** Photon (komoot) arama adresi: yazarken tamamlama ve işletme/POI (kafe, plaza, şirket…) araması. */
    const val PHOTON_BASE_URL: String = "https://photon.komoot.io"

    /** OpenStreetMap kullanım kuralları gereği tanımlayıcı bir User-Agent zorunludur. */
    const val USER_AGENT: String = "YolAsistaniNav/1.0 (Android; https://github.com/cengi7/yolasistaninav)"

    // ------------------------------------------------------------------
    // Trafik akış verisi (isteğe bağlı): rota çizgisini akıcı/yoğun/ağır renklendirmek için
    // ------------------------------------------------------------------

    /**
     * TomTom Traffic Flow API anahtarı (ücretsiz katman günde ~2.500 istek). Boşsa trafik renklendirmesi
     * kapalıdır ve rota mavi kalır; uygulama asla uydurma trafik rengi göstermez.
     *
     * Anahtar depoya YAZILMAZ: yerel `local.properties` dosyasına `TOMTOM_API_KEY=...` satırı eklenir
     * (veya derleme sırasında TOMTOM_API_KEY ortam değişkeni verilir); Gradle bunu BuildConfig'e gömer.
     */
    val TOMTOM_API_KEY: String = BuildConfig.TOMTOM_API_KEY

    const val TOMTOM_TRAFFIC_BASE_URL: String = "https://api.tomtom.com"

    /** Taşınabilir cihazlarda gereksiz veri indirmemek için Overpass sorgu alanı: İstanbul. */
    const val ISTANBUL_SOUTH: Double = 40.95
    const val ISTANBUL_WEST: Double = 28.68
    const val ISTANBUL_NORTH: Double = 41.10
    const val ISTANBUL_EAST: Double = 29.05

    /** Ağ istekleri için zaman aşımı (ms). */
    const val HTTP_TIMEOUT_MS: Int = 20_000

    /** Rota istekleri için zaman aşımı (ms): başarısız olursa kullanıcı çok beklemeden demo motora düşülür. */
    const val ROUTE_TIMEOUT_MS: Int = 9_000

    /** Adres arama istekleri için zaman aşımı (ms): kullanıcı arama kutusunda uzun süre beklemesin. */
    const val SEARCH_TIMEOUT_MS: Int = 8_000
}
