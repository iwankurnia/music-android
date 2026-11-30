package com.iwankurnia.music.feature.sources.downloads

/** The `downloads.state` column. */
enum class DlState { QUEUED, RUNNING, PAUSED, DONE, FAILED }

enum class DlEvent {
    /** Someone asked for the song on the phone. */
    ENQUEUE,
    /** The service picked it up. */
    START,
    COMPLETE,
    FAIL,
    /** The user paused it. */
    PAUSE,
    /** The user resumed it, or tried a failed one again. */
    RESUME,
    /** The network went away mid-transfer: back in the queue, the part file kept. */
    INTERRUPT,
    /** Cancelled, or the copy removed. */
    REMOVE,
}

/** How one download moves between states. Pure, so the tests cover every edge. */
object DownloadMachine {
    /** The next state, or null when the row goes away. Events that don't apply leave it as it is. */
    fun next(state: DlState?, event: DlEvent): DlState? = when (event) {
        DlEvent.REMOVE -> null
        DlEvent.ENQUEUE -> when (state) {
            null, DlState.FAILED, DlState.PAUSED -> DlState.QUEUED
            else -> state
        }
        DlEvent.START -> if (state == DlState.QUEUED) DlState.RUNNING else state
        DlEvent.COMPLETE -> if (state == DlState.RUNNING) DlState.DONE else state
        DlEvent.FAIL -> if (state == DlState.RUNNING || state == DlState.QUEUED) DlState.FAILED else state
        DlEvent.PAUSE -> if (state == DlState.QUEUED || state == DlState.RUNNING) DlState.PAUSED else state
        DlEvent.RESUME -> if (state == DlState.PAUSED || state == DlState.FAILED) DlState.QUEUED else state
        DlEvent.INTERRUPT -> if (state == DlState.RUNNING) DlState.QUEUED else state
    }

    /**
     * Where a transfer starts again: the end of the part file when it is a real prefix of the
     * song, else from the top (a part longer than the song means the song changed on the share).
     */
    fun resumeFrom(partLength: Long, total: Long): Long = if (partLength in 1 until total) partLength else 0L

    /** What a group of songs (an album) shows: the most active state wins. */
    fun groupState(states: Collection<DlState>): DlState = when {
        DlState.RUNNING in states -> DlState.RUNNING
        DlState.QUEUED in states -> DlState.QUEUED
        DlState.PAUSED in states -> DlState.PAUSED
        DlState.FAILED in states -> DlState.FAILED
        else -> DlState.DONE
    }
}

/** Whether downloads may run on the network there is now. */
object DownloadPolicy {
    enum class Verdict { GO, NO_NETWORK, WAIT_FOR_WIFI }

    fun verdict(connected: Boolean, metered: Boolean, wifiOnly: Boolean): Verdict = when {
        !connected -> Verdict.NO_NETWORK
        wifiOnly && metered -> Verdict.WAIT_FOR_WIFI
        else -> Verdict.GO
    }

    fun label(v: Verdict): String? = when (v) {
        Verdict.GO -> null
        Verdict.NO_NETWORK -> "Waiting for a network"
        Verdict.WAIT_FOR_WIFI -> "Waiting for Wi-Fi"
    }
}
