package com.yolasistani.nav.data.remote

/**
 * Harici harita/rota servislerinin adresleri ve anahtarları.
 *
 * Varsayılan değerler API anahtarı gerektirmeyen ücretsiz topluluk sunucularıdır.
 * Kendi sunucunuzu veya ticari bir sağlayıcıyı kullanmak için yalnızca bu dosyayı güncellemeniz yeterlidir.
 */
object ApiConfig {

    /** Valhalla rota motoru adresi (örn. kendi sunucunuz: "https://routes.ornek.com"). */
    const val VALHALLA_BASE_URL: String = "https://valhalla1.openstreetmap.de"

    /** Kendi Valhalla sunucunuzda API anahtarı zorunluysa buraya yazın (boşsa gönderilmez). */
    const val VALHALLA_API_KEY: String = ""

    /** OpenStreetMap Overpass kısıtlama sorgusu için adres. */
    const val OVERPASS_URL: String = "https://overpass-api.de/api/interpreter"

    /** OpenStreetMap Nominatim adres arama adresi. */
    const val NOMINATIM_BASE_URL: String = "https://nominatim.openstreetmap.org"

    /** OpenStreetMap kullanım kuralları gereği tanımlayıcı bir User-Agent zorunludur. */
    const val USER_AGENT: String = "YolAsistaniNav/1.0 (Android; https://github.com/cengi7/yolasistaninav)"

    // ------------------------------------------------------------------
    // Trafik akış verisi (isteğe bağlı): rota çizgisini akıcı/yoğun/ağır renklendirmek için
    // ------------------------------------------------------------------

    /**
     * TomTom Traffic Flow API anahtarı. developer.tomtom.com üzerinden ücretsiz kayıt ile alınır
     * (ücretsiz katman günde ~2.500 istek). Boşsa trafik renklendirmesi kapalıdır ve rota mavi kalır;
     * uygulama asla uydurma trafik rengi göstermez.
     */
    const val TOMTOM_API_KEY: String = ""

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
}
