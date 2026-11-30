package com.iwankurnia.music.core.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class ReplayGainMode { OFF, TRACK, ALBUM }

/** Every user setting in one place. Defaults are the canvas's defaults. */
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** First run finished (Welcome screen). */
    val onboarded: Boolean = false,
    // Library
    val skipShortFiles: Boolean = true,
    /** Folders left out of the library ("<source>:<sourceId>:<folder>"). */
    val excludedFolders: Set<String> = emptySet(),
    /** Files location ids whose songs are in the library. */
    val nasLocations: Set<String> = emptySet(),
    val lastScanAt: Long = 0,
    // Playback and sound
    val resumeOnHeadphones: Boolean = true,
    val androidAuto: Boolean = true,
    val gapless: Boolean = true,
    val crossfadeSeconds: Int = 0,
    val replayGain: ReplayGainMode = ReplayGainMode.ALBUM,
    val speed: Float = 1f,
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Flat",
    /** Ten bands in dB (31 Hz .. 16 kHz), comma separated. */
    val eqBands: String = "0,0,0,0,0,0,0,0,0,0",
    val bassBoost: Int = 0,
    val sleepFadeOut: Boolean = true,
    // Online without an account
    val lyricsOnline: Boolean = true,
    val artOnline: Boolean = true,
    // Downloads
    val downloadsWifiOnly: Boolean = true,
    val keepPlaylistsSynced: Boolean = true,
    // Widget
    val widgetOpacity: Int = 70,
)

private val Context.store by preferencesDataStore(name = "settings")

object SettingsStore {
    private object K {
        val theme = stringPreferencesKey("theme")
        val onboarded = booleanPreferencesKey("onboarded")
        val skipShort = booleanPreferencesKey("skip_short")
        val excluded = stringSetPreferencesKey("excluded_folders")
        val nas = stringSetPreferencesKey("nas_locations")
        val lastScan = stringPreferencesKey("last_scan_at")
        val resume = booleanPreferencesKey("resume_headphones")
        val auto = booleanPreferencesKey("android_auto")
        val gapless = booleanPreferencesKey("gapless")
        val crossfade = intPreferencesKey("crossfade")
        val replayGain = stringPreferencesKey("replay_gain")
        val speed = floatPreferencesKey("speed")
        val eqEnabled = booleanPreferencesKey("eq_enabled")
        val eqPreset = stringPreferencesKey("eq_preset")
        val eqBands = stringPreferencesKey("eq_bands")
        val bass = intPreferencesKey("bass_boost")
        val sleepFade = booleanPreferencesKey("sleep_fade")
        val lyricsOnline = booleanPreferencesKey("lyrics_online")
        val artOnline = booleanPreferencesKey("art_online")
        val wifiOnly = booleanPreferencesKey("downloads_wifi_only")
        val keepSynced = booleanPreferencesKey("keep_playlists_synced")
        val widgetOpacity = intPreferencesKey("widget_opacity")
    }

    fun flow(context: Context): Flow<AppSettings> = context.store.data.map { it.toSettings() }

    suspend fun get(context: Context): AppSettings = flow(context).first()

    suspend fun update(context: Context, change: (AppSettings) -> AppSettings) {
        context.store.edit { p ->
            val s = change(p.toSettings())
            p[K.theme] = s.theme.name
            p[K.onboarded] = s.onboarded
            p[K.skipShort] = s.skipShortFiles
            p[K.excluded] = s.excludedFolders
            p[K.nas] = s.nasLocations
            p[K.lastScan] = s.lastScanAt.toString()
            p[K.resume] = s.resumeOnHeadphones
            p[K.auto] = s.androidAuto
            p[K.gapless] = s.gapless
            p[K.crossfade] = s.crossfadeSeconds
            p[K.replayGain] = s.replayGain.name
            p[K.speed] = s.speed
            p[K.eqEnabled] = s.eqEnabled
            p[K.eqPreset] = s.eqPreset
            p[K.eqBands] = s.eqBands
            p[K.bass] = s.bassBoost
            p[K.sleepFade] = s.sleepFadeOut
            p[K.lyricsOnline] = s.lyricsOnline
            p[K.artOnline] = s.artOnline
            p[K.wifiOnly] = s.downloadsWifiOnly
            p[K.keepSynced] = s.keepPlaylistsSynced
            p[K.widgetOpacity] = s.widgetOpacity
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = this[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            onboarded = this[K.onboarded] ?: d.onboarded,
            skipShortFiles = this[K.skipShort] ?: d.skipShortFiles,
            excludedFolders = this[K.excluded] ?: d.excludedFolders,
            nasLocations = this[K.nas] ?: d.nasLocations,
            lastScanAt = this[K.lastScan]?.toLongOrNull() ?: d.lastScanAt,
            resumeOnHeadphones = this[K.resume] ?: d.resumeOnHeadphones,
            androidAuto = this[K.auto] ?: d.androidAuto,
            gapless = this[K.gapless] ?: d.gapless,
            crossfadeSeconds = this[K.crossfade] ?: d.crossfadeSeconds,
            replayGain = this[K.replayGain]?.let { runCatching { ReplayGainMode.valueOf(it) }.getOrNull() } ?: d.replayGain,
            speed = this[K.speed] ?: d.speed,
            eqEnabled = this[K.eqEnabled] ?: d.eqEnabled,
            eqPreset = this[K.eqPreset] ?: d.eqPreset,
            eqBands = this[K.eqBands] ?: d.eqBands,
            bassBoost = this[K.bass] ?: d.bassBoost,
            sleepFadeOut = this[K.sleepFade] ?: d.sleepFadeOut,
            lyricsOnline = this[K.lyricsOnline] ?: d.lyricsOnline,
            artOnline = this[K.artOnline] ?: d.artOnline,
            downloadsWifiOnly = this[K.wifiOnly] ?: d.downloadsWifiOnly,
            keepPlaylistsSynced = this[K.keepSynced] ?: d.keepPlaylistsSynced,
            widgetOpacity = this[K.widgetOpacity] ?: d.widgetOpacity,
        )
    }
}
