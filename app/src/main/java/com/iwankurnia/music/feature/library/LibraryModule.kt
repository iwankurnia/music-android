package com.iwankurnia.music.feature.library

import android.app.Application
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.ScanRegistry
import com.iwankurnia.music.core.data.ScanState
import com.iwankurnia.music.core.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Called once from MusicApp.onCreate: the library track's start-up wiring.
 *
 * - [ScanRegistry.fullScan]: the phone/SD/USB scan, then every extra scanner (network shares),
 *   keeping [ScanRegistry.state] current and recording AppSettings.lastScanAt.
 * - A rescan shortly after start (once onboarded), and a phone-only rescan whenever MediaStore
 *   reports a change while the app runs (debounced).
 */
object LibraryModule {
    /** Scans run here, so leaving a screen never stops one. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val mutex = Mutex()
    private val mediaChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    @OptIn(FlowPreview::class)
    fun install(app: Application) {
        // Runs in the module's own scope: leaving the screen that asked (Settings' "Scan again")
        // only stops the waiting, never the scan.
        ScanRegistry.fullScan = { ctx -> scope.launch { fullScan(ctx.applicationContext) }.join() }

        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { mediaChanges.tryEmit(Unit) }
        }
        runCatching {
            app.contentResolver.registerContentObserver(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), true, observer)
        }
        scope.launch {
            mediaChanges.debounce(3_000).collect {
                if (ready(app)) localScan(app)
            }
        }
        scope.launch {
            // Let the first screen draw before the disk gets busy.
            delay(1_500)
            if (ready(app)) fullScan(app)
        }
    }

    /** "Scan" / "Scan again" buttons: a full scan in the app's scope. */
    fun scanNow(context: Context) {
        val app = context.applicationContext
        scope.launch { ScanRegistry.fullScan(app) }
    }

    /** Re-reads the phone, SD and USB only (after a folder is left out or brought back). */
    fun rescanLocal(context: Context) {
        val app = context.applicationContext
        scope.launch { localScan(app) }
    }

    private suspend fun ready(context: Context): Boolean =
        runCatching { SettingsStore.get(context).onboarded }.getOrDefault(false)

    private suspend fun fullScan(context: Context) {
        if (!mutex.tryLock()) {
            // One is running already: wait for it rather than scanning twice.
            mutex.withLock { }
            return
        }
        try {
            val state = ScanRegistry.state
            state.value = ScanState(running = true, stage = "This phone")
            var error: String? = null
            var found = 0
            try {
                found = LibraryScanner.scan(context) { st -> state.value = st }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Could not read the songs on this phone"
            }
            for (extra in ScanRegistry.extra) {
                val base = found
                try {
                    found += extra.scan(context) { st -> state.value = st.copy(running = true, found = base + st.found) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: "A network share could not be read"
                }
            }
            val now = System.currentTimeMillis()
            runCatching { SettingsStore.update(context) { it.copy(lastScanAt = now) } }
            state.value = ScanState(running = false, found = found, done = 1, total = 1, finishedAt = now, error = error)
            Library.changed()
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun localScan(context: Context) {
        mutex.withLock {
            val state = ScanRegistry.state
            val before = state.value
            try {
                LibraryScanner.scan(context) { st -> state.value = st }
                state.value = before.copy(running = false, finishedAt = System.currentTimeMillis())
            } catch (e: CancellationException) {
                state.value = before.copy(running = false)
                throw e
            } catch (e: Exception) {
                state.value = before.copy(running = false, error = e.message)
            }
            Library.changed()
        }
    }
}
