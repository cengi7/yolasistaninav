package com.yolasistani.nav

import android.app.Application
import android.content.Context
import com.yolasistani.nav.di.ServiceLocator
import org.osmdroid.config.Configuration
import java.io.File

class YolAsistaniApp : Application() {

    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
        configureOsmdroid()
    }

    private fun configureOsmdroid() {
        val prefs = getSharedPreferences("osmdroid", Context.MODE_PRIVATE)
        val config = Configuration.getInstance()
        config.load(this, prefs)
        // OpenStreetMap karo sunucuları tanımlayıcı bir User-Agent ister.
        config.userAgentValue = "$packageName (Yol Asistani navigasyon; https://github.com/cengi7/yolasistaninav)"
        // Karo önbelleğini yalnızca uygulamaya özel dizinde tut (depolama izni gerekmez).
        val basePath = File(filesDir, "osmdroid")
        val tileCache = File(basePath, "tiles")
        if (!basePath.exists()) basePath.mkdirs()
        if (!tileCache.exists()) tileCache.mkdirs()
        config.osmdroidBasePath = basePath
        config.osmdroidTileCache = tileCache
        config.tileFileSystemCacheMaxBytes = 200L * 1024 * 1024
    }
}
