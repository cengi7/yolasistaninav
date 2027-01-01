package com.yolasistani.nav

import com.yolasistani.nav.domain.model.MapStyle
import com.yolasistani.nav.ui.components.MapTiles
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase

/**
 * Harita karo kaynaklarının regresyon testleri.
 *
 * 2026'da CARTO basemaps (basemaps.cartocdn.com) API anahtarı olmadan yalnızca
 * "API KEY REQUIRED" filigranlı boş karo döndürmeye başladı; bu yüzden Gece/Açık stiller
 * anahtarsız çalışan Esri Gray Canvas servislerine taşındı. Bu testler bir daha
 * anahtar isteyen bir kaynağa dönülmesini engeller.
 */
class TileSourceTest {

    @Test
    fun noTileSourceRequiresApiKey() {
        MapStyle.values().forEach { style ->
            val source = online(MapTiles.tileSourceFor(style))
            val baseUrl = source.baseUrl.lowercase()
            assertFalse("${style.name} hâlâ CARTO kullanıyor: $baseUrl", baseUrl.contains("cartocdn"))
            assertFalse("${style.name} API anahtarı istiyor: $baseUrl", baseUrl.contains("apikey"))
            MapTiles.labelSourceFor(style)?.let { online(it) }?.let { label ->
                val labelUrl = label.baseUrl.lowercase()
                assertFalse("${style.name} yazı katmanı CARTO kullanıyor: $labelUrl", labelUrl.contains("cartocdn"))
            }
        }
    }

    @Test
    fun nightAndLightStylesUseEsriGrayCanvasBaseAndReference() {
        assertTrue(online(MapTiles.tileSourceFor(MapStyle.NIGHT)).baseUrl.contains("World_Dark_Gray_Base"))
        assertTrue(online(MapTiles.tileSourceFor(MapStyle.LIGHT)).baseUrl.contains("World_Light_Gray_Base"))
        assertTrue(online(MapTiles.labelSourceFor(MapStyle.NIGHT)!!).baseUrl.contains("World_Dark_Gray_Reference"))
        assertTrue(online(MapTiles.labelSourceFor(MapStyle.LIGHT)!!).baseUrl.contains("World_Light_Gray_Reference"))
        assertNotNull(online(MapTiles.tileSourceFor(MapStyle.SATELLITE)))
        assertNull(MapTiles.labelSourceFor(MapStyle.STANDARD))
        assertNull(MapTiles.labelSourceFor(MapStyle.SATELLITE))
        assertNull(MapTiles.labelSourceFor(MapStyle.TERRAIN))
    }

    @Test
    fun esriTileUrlUsesZyxOrder() {
        val url = online(MapTiles.tileSourceFor(MapStyle.NIGHT)).getTileURLString(org.osmdroid.util.MapTileIndex.getTileIndex(14, 9510, 6140))
        // Esri: /tile/{z}/{y}/{x}
        assertEqualsUrl(
            "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/14/6140/9510",
            url
        )
        val labelUrl = online(MapTiles.labelSourceFor(MapStyle.LIGHT)!!).getTileURLString(org.osmdroid.util.MapTileIndex.getTileIndex(14, 9510, 6140))
        assertEqualsUrl(
            "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Light_Gray_Reference/MapServer/tile/14/6140/9510",
            labelUrl
        )
    }

    @Test
    fun esriSourcesSupportOverzoomUpToNavigationZoom() {
        // Esri Gray Canvas karoları z16'ya kadar var; osmdroid daha yüksek zoomlarda z16'yı büyütür.
        assertEqualsInt(16, MapTiles.tileSourceFor(MapStyle.NIGHT).maximumZoomLevel)
        assertEqualsInt(16, MapTiles.tileSourceFor(MapStyle.LIGHT).maximumZoomLevel)
        assertTrue(MapTiles.maxZoomFor(MapStyle.NIGHT) >= 18.0)
        assertTrue(MapTiles.maxZoomFor(MapStyle.LIGHT) >= 18.0)
    }

    private fun online(source: ITileSource): OnlineTileSourceBase = source as OnlineTileSourceBase

    private fun assertEqualsUrl(expected: String, actual: String) = org.junit.Assert.assertEquals(expected, actual)
    private fun assertEqualsInt(expected: Int, actual: Int) = org.junit.Assert.assertEquals(expected, actual)
}
