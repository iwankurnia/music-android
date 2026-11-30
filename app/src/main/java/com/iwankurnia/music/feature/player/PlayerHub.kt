package com.iwankurnia.music.feature.player

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

enum class SleepMode { OFF, MINUTES, END_OF_SONG, END_OF_ALBUM }

/** The sleep timer: [endsAt] (wall clock) for MINUTES; [minutes] is the choice that set it. */
data class SleepState(val mode: SleepMode = SleepMode.OFF, val endsAt: Long? = null, val minutes: Int = 0) {
    val on: Boolean get() = mode != SleepMode.OFF
}

/**
 * State the service and the screens share inside the app's one process: the sleep timer, the
 * current output's name and the player's own small preferences (Keep playing, lyrics size).
 */
object PlayerHub {
    val sleep = MutableStateFlow(SleepState())

    /** "This phone", "Wired headphones", the Bluetooth device's name, or the network speaker. */
    val outputName = MutableStateFlow("This phone")

    /** Up next's Keep playing: append similar songs from the library when the queue runs out. */
    val keepPlaying = MutableStateFlow(true)

    /** Lyrics text size: large (canvas default) or small. */
    val lyricsLarge = MutableStateFlow(true)

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("player", Context.MODE_PRIVATE)
        prefs = p
        keepPlaying.value = p.getBoolean("keep_playing", true)
        lyricsLarge.value = p.getBoolean("lyrics_large", true)
    }

    fun setKeepPlaying(on: Boolean) {
        keepPlaying.value = on
        prefs?.edit()?.putBoolean("keep_playing", on)?.apply()
    }

    fun setLyricsLarge(on: Boolean) {
        lyricsLarge.value = on
        prefs?.edit()?.putBoolean("lyrics_large", on)?.apply()
    }

    fun setSleep(mode: SleepMode, minutes: Int = 0, now: Long = System.currentTimeMillis()) {
        sleep.value = when (mode) {
            SleepMode.OFF -> SleepState()
            SleepMode.MINUTES -> SleepState(mode, endsAt = now + minutes * 60_000L, minutes = minutes)
            else -> SleepState(mode)
        }
    }
}
