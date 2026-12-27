package com.yolasistani.nav.data.demo

import com.yolasistani.nav.domain.model.EdgeConstraints
import com.yolasistani.nav.domain.model.HazardType
import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.MapHazard
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.model.RoadClass
import com.yolasistani.nav.domain.model.RoadEdge
import com.yolasistani.nav.domain.model.RoadNode

/**
 * İnternet veya API anahtarı gerektirmeyen, İstanbul merkezli gerçekçi demo/simülasyon ağı.
 * Düğümler gerçek semt koordinatlarına yakın seçilmiştir; kenarlar OSM kısıtlama
 * etiketlerinin (maxheight, maxweight, smoothness, surface, tunnel, bridge...) karşılığını taşır.
 */
object DemoNetworkData {

    private data class NodeSpec(val id: String, val name: String, val lat: Double, val lng: Double, val subtitle: String)

    private data class EdgeSpec(
        val id: String,
        val from: String,
        val to: String,
        val name: String,
        val roadClass: RoadClass,
        val speedKmh: Double,
        val constraints: EdgeConstraints = EdgeConstraints(),
        val hazardIds: List<String> = emptyList()
    )

    private data class HazardSpec(
        val id: String,
        val type: HazardType,
        val name: String,
        val description: String,
        val severity: Int,
        val segmentId: String,
        val fraction: Double = 0.5,
        val maxHeightMeters: Double? = null,
        val maxWeightTons: Double? = null,
        val maxWidthMeters: Double? = null,
        val maxLengthMeters: Double? = null
    )

    const val DEFAULT_ORIGIN_NODE_ID = "taksim"
    const val DEFAULT_DESTINATION_NODE_ID = "bayrampasa"

    private val nodeSpecs = listOf(
        NodeSpec("taksim", "Taksim Meydanı", 41.0370, 28.9850, "Beyoğlu, İstanbul"),
        NodeSpec("sishane", "Şişhane", 41.0295, 28.9745, "Beyoğlu, İstanbul"),
        NodeSpec("karakoy", "Karaköy", 41.0225, 28.9755, "Beyoğlu, İstanbul"),
        NodeSpec("eminonu", "Eminönü", 41.0175, 28.9710, "Fatih, İstanbul"),
        NodeSpec("sultanahmet", "Sultanahmet Meydanı", 41.0055, 28.9765, "Fatih, İstanbul"),
        NodeSpec("unkapani", "Unkapanı", 41.0235, 28.9500, "Fatih, İstanbul"),
        NodeSpec("fatih", "Fatih – Balat", 41.0265, 28.9435, "Fatih, İstanbul"),
        NodeSpec("ayvansaray", "Ayvansaray", 41.0395, 28.9430, "Fatih, İstanbul"),
        NodeSpec("topkapi", "Topkapı", 41.0155, 28.9210, "Fatih, İstanbul"),
        NodeSpec("bayrampasa", "Büyük İstanbul Otogarı", 41.0395, 28.8940, "Bayrampaşa, İstanbul"),
        NodeSpec("kucukkoy", "Küçükköy", 41.0480, 28.9280, "Gaziosmanpaşa, İstanbul"),
        NodeSpec("halicioglu", "Halıcıoğlu", 41.0515, 28.9470, "Beyoğlu, İstanbul"),
        NodeSpec("okmeydani", "Okmeydanı", 41.0560, 28.9660, "Şişli, İstanbul"),
        NodeSpec("sisli", "Şişli", 41.0605, 28.9870, "Şişli, İstanbul"),
        NodeSpec("mecidiyekoy", "Mecidiyeköy", 41.0660, 29.0000, "Şişli, İstanbul"),
        NodeSpec("zincirlikuyu", "Zincirlikuyu", 41.0670, 29.0105, "Beşiktaş, İstanbul"),
        NodeSpec("levent", "Levent", 41.0815, 29.0100, "Beşiktaş, İstanbul"),
        NodeSpec("besiktas", "Beşiktaş", 41.0425, 29.0070, "Beşiktaş, İstanbul"),
        NodeSpec("bakirkoy", "Bakırköy", 40.9810, 28.8720, "Bakırköy, İstanbul"),
        NodeSpec("florya", "Florya", 40.9780, 28.7900, "Bakırköy, İstanbul"),
        NodeSpec("avcilar", "Avcılar", 40.9800, 28.7210, "Avcılar, İstanbul")
    )

    private val edgeSpecs = listOf(
        EdgeSpec("taksim-sishane", "taksim", "sishane", "Tarlabaşı Bulvarı", RoadClass.ARTERIAL, 40.0),
        EdgeSpec("taksim-besiktas", "taksim", "besiktas", "Dolmabahçe – Beşiktaş Caddesi", RoadClass.LOCAL, 35.0),
        EdgeSpec("taksim-sisli", "taksim", "sisli", "Cumhuriyet Caddesi", RoadClass.ARTERIAL, 40.0),
        EdgeSpec(
            "sishane-karakoy", "sishane", "karakoy", "Tersane Caddesi", RoadClass.LOCAL, 30.0,
            constraints = EdgeConstraints(steepRamp = true, narrowStreet = true, sharpTurn = true),
            hazardIds = listOf("h_karakoy_sokak")
        ),
        EdgeSpec("sishane-unkapani", "sishane", "unkapani", "Atatürk Bulvarı (Şişhane – Unkapanı)", RoadClass.ARTERIAL, 45.0),
        EdgeSpec(
            "karakoy-eminonu", "karakoy", "eminonu", "Galata Köprüsü", RoadClass.ARTERIAL, 40.0,
            constraints = EdgeConstraints(bridge = true, maxWeightTons = 20.0),
            hazardIds = listOf("h_galata")
        ),
        EdgeSpec("karakoy-besiktas", "karakoy", "besiktas", "Kemeraltı – Çırağan Caddesi", RoadClass.LOCAL, 40.0),
        EdgeSpec(
            "eminonu-sultanahmet", "eminonu", "sultanahmet", "Divan Yolu", RoadClass.STREET, 30.0,
            constraints = EdgeConstraints(
                narrowStreet = true, surface = "cobblestone", smoothness = "bad", noTruck = true
            ),
            hazardIds = listOf("h_divan")
        ),
        EdgeSpec("eminonu-unkapani", "eminonu", "unkapani", "Ragıp Gümüşpala Caddesi", RoadClass.ARTERIAL, 35.0),
        EdgeSpec(
            "unkapani-fatih", "unkapani", "fatih", "Atatürk Bulvarı – Unkapanı Alt Geçidi", RoadClass.ARTERIAL, 45.0,
            constraints = EdgeConstraints(
                maxHeightMeters = 2.8, speedBump = true, tunnel = true
            ),
            hazardIds = listOf("h_unkapani", "h_unkapani_kasis", "h_unkapani_tunnel")
        ),
        EdgeSpec("unkapani-ayvansaray", "unkapani", "ayvansaray", "Haliç Sahil Yolu", RoadClass.LOCAL, 35.0),
        EdgeSpec(
            "fatih-ayvansaray", "fatih", "ayvansaray", "Balat – Fener Caddesi", RoadClass.STREET, 25.0,
            constraints = EdgeConstraints(
                narrowStreet = true, sharpTurn = true, surface = "cobblestone", smoothness = "bad", noTruck = true
            ),
            hazardIds = listOf("h_balat")
        ),
        EdgeSpec(
            "fatih-topkapi", "fatih", "topkapi", "Vatan Caddesi", RoadClass.ARTERIAL, 45.0,
            constraints = EdgeConstraints(truckRestrictedHours = true),
            hazardIds = listOf("h_vatan")
        ),
        EdgeSpec("topkapi-bayrampasa", "topkapi", "bayrampasa", "Otogar Bağlantı Yolu (Topkapı – Bayrampaşa)", RoadClass.ARTERIAL, 50.0),
        EdgeSpec("bayrampasa-kucukkoy", "bayrampasa", "kucukkoy", "Küçükköy – Otogar Bağlantı Yolu", RoadClass.ARTERIAL, 45.0),
        EdgeSpec(
            "kucukkoy-halicioglu", "kucukkoy", "halicioglu", "Halıcıoğlu Caddesi", RoadClass.ARTERIAL, 45.0,
            constraints = EdgeConstraints(steepRamp = true),
            hazardIds = listOf("h_halicioglu_ramp")
        ),
        EdgeSpec(
            "halicioglu-ayvansaray", "halicioglu", "ayvansaray", "Haliç Köprüsü (E-5)", RoadClass.HIGHWAY, 70.0,
            constraints = EdgeConstraints(bridge = true, maxWeightTons = 12.0),
            hazardIds = listOf("h_halic_bridge")
        ),
        EdgeSpec("halicioglu-okmeydani", "halicioglu", "okmeydani", "Piyalepaşa Bulvarı (Halıcıoğlu – Okmeydanı)", RoadClass.ARTERIAL, 50.0),
        EdgeSpec("okmeydani-sisli", "okmeydani", "sisli", "Piyalepaşa Bulvarı (Okmeydanı – Şişli)", RoadClass.ARTERIAL, 50.0),
        EdgeSpec(
            "sisli-mecidiyekoy", "sisli", "mecidiyekoy", "Büyükdere Caddesi – Mecidiyeköy Alt Geçidi", RoadClass.ARTERIAL, 50.0,
            constraints = EdgeConstraints(maxHeightMeters = 3.2, tunnel = true),
            hazardIds = listOf("h_mecidiyekoy")
        ),
        EdgeSpec("mecidiyekoy-zincirlikuyu", "mecidiyekoy", "zincirlikuyu", "Büyükdere Caddesi", RoadClass.ARTERIAL, 45.0),
        EdgeSpec(
            "zincirlikuyu-besiktas", "zincirlikuyu", "besiktas", "Barbaros Bulvarı", RoadClass.ARTERIAL, 50.0,
            constraints = EdgeConstraints(steepRamp = true),
            hazardIds = listOf("h_barbaros_ramp")
        ),
        EdgeSpec("zincirlikuyu-levent", "zincirlikuyu", "levent", "Büyükdere Caddesi (Levent)", RoadClass.ARTERIAL, 50.0),
        EdgeSpec(
            "ayvansaray-topkapi", "ayvansaray", "topkapi", "Ayvansaray – Topkapı Caddesi", RoadClass.LOCAL, 35.0,
            constraints = EdgeConstraints(sharpTurn = true)
        ),
        EdgeSpec("topkapi-bakirkoy", "topkapi", "bakirkoy", "Millet Caddesi (Topkapı – Bakırköy)", RoadClass.ARTERIAL, 60.0),
        EdgeSpec(
            "bakirkoy-florya", "bakirkoy", "florya", "Florya Sahil Yolu", RoadClass.LOCAL, 35.0,
            constraints = EdgeConstraints(speedBump = true),
            hazardIds = listOf("h_florya_kasis")
        ),
        EdgeSpec(
            "florya-avcilar-e5", "florya", "avcilar", "E-5 Avcılar Bağlantısı", RoadClass.HIGHWAY, 80.0,
            constraints = EdgeConstraints(noMotorcycle = true),
            hazardIds = listOf("h_avcilar_moto")
        ),
        EdgeSpec("florya-avcilar-sahil", "florya", "avcilar", "Avcılar Sahil Yolu", RoadClass.LOCAL, 40.0)
    )

    private val hazardSpecs = listOf(
        HazardSpec(
            "h_unkapani", HazardType.LOW_CLEARANCE, "Unkapanı Alt Geçidi",
            "2,8 m gabari sınırı: minibüs, kamyon ve TIR geçemez", 2, "unkapani-fatih",
            maxHeightMeters = 2.8
        ),
        HazardSpec(
            "h_unkapani_kasis", HazardType.SPEED_BUMP, "Unkapanı Alt Geçidi – yüksek kasis",
            "Alt geçit girişindeki kasis alçak şasili araçlara zarar verebilir", 1, "unkapani-fatih",
            fraction = 0.3
        ),
        HazardSpec(
            "h_unkapani_tunnel", HazardType.TUNNEL, "Unkapanı Alt Geçidi – tünel",
            "Tünel içi geçiş: tünelden kaçınma tercihi açıkken motosiklet için kullanılmaz", 1, "unkapani-fatih",
            fraction = 0.7
        ),
        HazardSpec(
            "h_karakoy_sokak", HazardType.WIDTH_LIMIT, "Karaköy – Tersane Caddesi dar yokuş",
            "Dar sokak, dik rampa ve keskin dönüş", 2, "sishane-karakoy", maxWidthMeters = 2.2
        ),
        HazardSpec(
            "h_galata", HazardType.BRIDGE, "Galata Köprüsü",
            "20 t ağırlık sınırı olan köprü", 1, "karakoy-eminonu", maxWeightTons = 20.0
        ),
        HazardSpec(
            "h_divan", HazardType.TRUCK_BAN, "Divan Yolu (Tarihi Yarımada)",
            "Kamyon girişi yasak; dar ve taş döşeme yol", 2, "eminonu-sultanahmet"
        ),
        HazardSpec(
            "h_balat", HazardType.WIDTH_LIMIT, "Balat – Fener dar sokakları",
            "Dar sokaklar, keskin dönüşler ve arnavut kaldırımı", 2, "fatih-ayvansaray", maxWidthMeters = 2.4
        ),
        HazardSpec(
            "h_vatan", HazardType.TRUCK_BAN, "Vatan Caddesi kamyon yasak saatleri",
            "07:00-10:00 ve 17:00-20:00 arasında kamyon girişi kısıtlı", 1, "fatih-topkapi"
        ),
        HazardSpec(
            "h_halicioglu_ramp", HazardType.STEEP_RAMP, "Halıcıoğlu dik rampa",
            "Alçak şasili araçlarda sürtme riski", 1, "kucukkoy-halicioglu"
        ),
        HazardSpec(
            "h_halic_bridge", HazardType.WEIGHT_LIMIT, "Haliç Köprüsü",
            "12 t ağırlık sınırı: 12 ton üzeri araçlar geçemez", 2, "halicioglu-ayvansaray",
            maxWeightTons = 12.0
        ),
        HazardSpec(
            "h_mecidiyekoy", HazardType.LOW_CLEARANCE, "Mecidiyeköy Alt Geçidi",
            "3,2 m gabari sınırı: kamyon ve TIR geçemez", 2, "sisli-mecidiyekoy",
            maxHeightMeters = 3.2
        ),
        HazardSpec(
            "h_barbaros_ramp", HazardType.STEEP_RAMP, "Barbaros Bulvarı dik yokuş",
            "Alçak şasili araçlarda sürtme riski", 1, "zincirlikuyu-besiktas"
        ),
        HazardSpec(
            "h_florya_kasis", HazardType.SPEED_BUMP, "Florya Sahil Yolu kasisleri",
            "Çok sayıda yüksek kasis", 1, "bakirkoy-florya"
        ),
        HazardSpec(
            "h_avcilar_moto", HazardType.MOTORCYCLE_BAN, "E-5 Avcılar Bağlantısı",
            "Bu kesimde motosiklet girişi yasak; sahil yolunu kullanın", 2, "florya-avcilar-e5"
        )
    )

    val nodes: List<RoadNode> = nodeSpecs.map { RoadNode(it.id, it.name, LatLng(it.lat, it.lng)) }

    val nodesById: Map<String, RoadNode> = nodes.associateBy { it.id }

    val edges: List<RoadEdge> = edgeSpecs.map { spec ->
        val from = nodesById.getValue(spec.from)
        val to = nodesById.getValue(spec.to)
        RoadEdge(
            id = spec.id,
            from = spec.from,
            to = spec.to,
            name = spec.name,
            roadClass = spec.roadClass,
            speedKmh = spec.speedKmh,
            lengthMeters = from.position.distanceMetersTo(to.position),
            constraints = spec.constraints,
            hazardIds = spec.hazardIds
        )
    }

    val edgesById: Map<String, RoadEdge> = edges.associateBy { it.id }

    val hazards: List<MapHazard> = hazardSpecs.map { spec ->
        val edge = edgesById.getValue(spec.segmentId)
        val a = nodesById.getValue(edge.from).position
        val b = nodesById.getValue(edge.to).position
        val f = spec.fraction
        MapHazard(
            id = spec.id,
            position = LatLng(a.lat + (b.lat - a.lat) * f, a.lng + (b.lng - a.lng) * f),
            type = spec.type,
            name = spec.name,
            description = spec.description,
            maxHeightMeters = spec.maxHeightMeters,
            maxWeightTons = spec.maxWeightTons,
            maxWidthMeters = spec.maxWidthMeters,
            maxLengthMeters = spec.maxLengthMeters,
            severity = spec.severity,
            roadSegmentIds = listOf(spec.segmentId)
        )
    }

    val hazardsById: Map<String, MapHazard> = hazards.associateBy { it.id }

    val places: List<Place> = nodeSpecs.map { spec ->
        Place(
            id = "place_${spec.id}",
            name = spec.name,
            subtitle = spec.subtitle,
            position = nodesById.getValue(spec.id).position,
            nodeId = spec.id
        )
    }

    val defaultOrigin: Place = places.first { it.nodeId == DEFAULT_ORIGIN_NODE_ID }

    val defaultDestination: Place = places.first { it.nodeId == DEFAULT_DESTINATION_NODE_ID }

    fun placeByNodeId(nodeId: String): Place? = places.firstOrNull { it.nodeId == nodeId }

    /** Verilen koordinata en yakın ağ düğümünü bulur (harita uzun basma seçimi için). */
    fun nearestNode(position: LatLng): RoadNode = nodes.minBy { it.position.distanceMetersTo(position) }

    /** Arama kutusuna yazılan metne göre demo yerlerini filtreler (Türkçe küçük harf duyarsız). */
    fun searchPlaces(query: String): List<Place> {
        val q = query.trim().lowercase(java.util.Locale.forLanguageTag("tr-TR"))
        if (q.isEmpty()) return emptyList()
        return places.filter { place ->
            val haystack = (place.name + " " + place.subtitle).lowercase(java.util.Locale.forLanguageTag("tr-TR"))
            haystack.contains(q)
        }
    }
}
