package com.yolasistani.nav.data.profile

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.yolasistani.nav.domain.model.RoutingMode
import com.yolasistani.nav.domain.model.ThemeMode
import com.yolasistani.nav.domain.model.VehicleProfile
import com.yolasistani.nav.domain.model.VehicleType
import com.yolasistani.nav.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "yol_asistani_settings")

/** Araç profilleri ve uygulama tercihlerini Jetpack DataStore'da saklar. */
class DataStoreSettingsRepository(private val context: Context) : SettingsRepository {

    private object Keys {
        val SELECTED_VEHICLE = stringPreferencesKey("selected_vehicle")
        // v2: eski sürümde varsayılan "demo" olarak kalıp kaydedilmiş olabilecek değeri yok sayıp canlı modla başla
        val ROUTING_MODE = stringPreferencesKey("routing_mode_v2")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        fun profile(type: VehicleType) = stringPreferencesKey("profile_${type.name}")
    }

    private val safeData: Flow<Preferences> = context.settingsDataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    override fun observeProfiles(): Flow<Map<VehicleType, VehicleProfile>> = safeData.map { prefs ->
        VehicleType.values().associateWith { type ->
            prefs[Keys.profile(type)]?.let { ProfileJson.decode(it) } ?: VehicleProfile.defaultFor(type)
        }
    }

    override fun observeSelectedVehicle(): Flow<VehicleType> = safeData.map { prefs ->
        val raw = prefs[Keys.SELECTED_VEHICLE]
        runCatching { VehicleType.valueOf(raw ?: "") }.getOrDefault(VehicleType.CAR)
    }

    override fun observeRoutingMode(): Flow<RoutingMode> = safeData.map { prefs ->
        val raw = prefs[Keys.ROUTING_MODE]
        runCatching { RoutingMode.valueOf(raw ?: "") }.getOrDefault(RoutingMode.ONLINE)
    }

    override fun observeThemeMode(): Flow<ThemeMode> = safeData.map { prefs ->
        val raw = prefs[Keys.THEME_MODE]
        runCatching { ThemeMode.valueOf(raw ?: "") }.getOrDefault(ThemeMode.AUTO)
    }

    override suspend fun saveProfile(profile: VehicleProfile) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.profile(profile.type)] = ProfileJson.encode(profile)
        }
    }

    override suspend fun saveSelectedVehicle(type: VehicleType) {
        context.settingsDataStore.edit { prefs -> prefs[Keys.SELECTED_VEHICLE] = type.name }
    }

    override suspend fun saveRoutingMode(mode: RoutingMode) {
        context.settingsDataStore.edit { prefs -> prefs[Keys.ROUTING_MODE] = mode.name }
    }

    override suspend fun saveThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { prefs -> prefs[Keys.THEME_MODE] = mode.name }
    }
}

/** Araç profilini JSON'a yazıp okur. Bozuk veri durumunda null döner (varsayılan profil kullanılır). */
internal object ProfileJson {

    fun encode(p: VehicleProfile): String = JSONObject().apply {
        put("type", p.type.name)
        put("heightMeters", p.heightMeters)
        put("widthMeters", p.widthMeters)
        put("lengthMeters", p.lengthMeters)
        put("totalWeightTons", p.totalWeightTons)
        put("axleWeightTons", p.axleWeightTons)
        put("avoidLowClearance", p.avoidLowClearance)
        put("avoidSpeedBumps", p.avoidSpeedBumps)
        put("avoidTunnels", p.avoidTunnels)
        put("preferHighways", p.preferHighways)
        put("avoidTolls", p.avoidTolls)
        put("hazmat", p.hazmat)
        put("avoidTruckRestrictedHours", p.avoidTruckRestrictedHours)
        put("avoidNarrowStreets", p.avoidNarrowStreets)
        put("avoidSharpTurns", p.avoidSharpTurns)
    }.toString()

    fun decode(text: String): VehicleProfile? = runCatching {
        val o = JSONObject(text)
        val type = VehicleType.valueOf(o.getString("type"))
        val def = VehicleProfile.defaultFor(type)
        VehicleProfile(
            type = type,
            heightMeters = o.optDouble("heightMeters", def.heightMeters),
            widthMeters = o.optDouble("widthMeters", def.widthMeters),
            lengthMeters = o.optDouble("lengthMeters", def.lengthMeters),
            totalWeightTons = o.optDouble("totalWeightTons", def.totalWeightTons),
            axleWeightTons = o.optDouble("axleWeightTons", def.axleWeightTons),
            avoidLowClearance = o.optBoolean("avoidLowClearance", def.avoidLowClearance),
            avoidSpeedBumps = o.optBoolean("avoidSpeedBumps", def.avoidSpeedBumps),
            avoidTunnels = o.optBoolean("avoidTunnels", def.avoidTunnels),
            preferHighways = o.optBoolean("preferHighways", def.preferHighways),
            avoidTolls = o.optBoolean("avoidTolls", def.avoidTolls),
            hazmat = o.optBoolean("hazmat", def.hazmat),
            avoidTruckRestrictedHours = o.optBoolean("avoidTruckRestrictedHours", def.avoidTruckRestrictedHours),
            avoidNarrowStreets = o.optBoolean("avoidNarrowStreets", def.avoidNarrowStreets),
            avoidSharpTurns = o.optBoolean("avoidSharpTurns", def.avoidSharpTurns)
        )
    }.getOrNull()
}
