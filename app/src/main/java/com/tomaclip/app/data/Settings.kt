package com.tomaclip.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "ajustes")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val autoUpdateEngine: Boolean = true,
    val autoUpdateApp: Boolean = true,
)

class SettingsRepo(context: Context) {
    private val store = context.applicationContext.dataStore

    private object Keys {
        val THEME = intPreferencesKey("tema")
        val AUTO_ENGINE = booleanPreferencesKey("auto_motor")
        val AUTO_APP = booleanPreferencesKey("auto_app")
        val LAST_ENGINE = longPreferencesKey("ultima_act_motor")
        val LAST_APP = longPreferencesKey("ultima_busqueda_app")
    }

    val settings: Flow<AppSettings> = store.data.map { p ->
        AppSettings(
            theme = ThemeMode.entries.getOrElse(p[Keys.THEME] ?: 0) { ThemeMode.SYSTEM },
            autoUpdateEngine = p[Keys.AUTO_ENGINE] ?: true,
            autoUpdateApp = p[Keys.AUTO_APP] ?: true,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setTheme(mode: ThemeMode) = store.edit { it[Keys.THEME] = mode.ordinal }
    suspend fun setAutoUpdateEngine(on: Boolean) = store.edit { it[Keys.AUTO_ENGINE] = on }
    suspend fun setAutoUpdateApp(on: Boolean) = store.edit { it[Keys.AUTO_APP] = on }

    suspend fun lastEngineUpdate(): Long = store.data.first()[Keys.LAST_ENGINE] ?: 0L
    suspend fun markEngineUpdated() = store.edit { it[Keys.LAST_ENGINE] = System.currentTimeMillis() }

    suspend fun lastAppCheck(): Long = store.data.first()[Keys.LAST_APP] ?: 0L
    suspend fun markAppChecked() = store.edit { it[Keys.LAST_APP] = System.currentTimeMillis() }
}
