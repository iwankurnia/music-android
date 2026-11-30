package com.iwankurnia.music.core.data

import android.content.Context
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Progress of a library scan, shown on Welcome and in Settings. */
data class ScanState(
    val running: Boolean = false,
    /** "This phone", "SD card", "Home NAS"… what is being read now. */
    val stage: String = "",
    val found: Int = 0,
    val done: Int = 0,
    val total: Int = 0,
    val finishedAt: Long = 0,
    val error: String? = null,
)

/**
 * A network share that can be scanned (a location saved in Files), for Welcome's "Your music"
 * list. [detail] reads like "From Files · SMB · /Music".
 */
data class NasSource(val id: String, val name: String, val detail: String)

/** A source that adds songs to the library beyond the phone's own (the sources track's NAS scan). */
interface ExtraScanner {
    /** Scans and writes songs with [Library.upsertSongs]; reports progress; returns songs found. */
    suspend fun scan(context: Context, progress: (ScanState) -> Unit): Int
}

/**
 * Who scans what. The library track owns the phone/SD/USB scan and sets [fullScan] (which runs
 * its own scan, then every [extra] scanner, and keeps [state] current). Other tracks register
 * extra scanners in their Module.install and call [fullScan] for "Scan again".
 */
object ScanRegistry {
    val extra = CopyOnWriteArrayList<ExtraScanner>()
    val state = MutableStateFlow(ScanState())
    @Volatile
    var fullScan: suspend (Context) -> Unit = { _ -> }
    @Volatile
    var nasSources: suspend (Context) -> List<NasSource> = { _ -> emptyList() }
    fun stateFlow(): StateFlow<ScanState> = state

    /**
     * The network shares the sources track can scan, listed on Welcome (switched on ones go into
     * AppSettings.nasLocations). The sources track sets it; until then there are none.
     */
    @Volatile
    var nasSources: suspend (Context) -> List<NasSource> = { _ -> emptyList() }
}
