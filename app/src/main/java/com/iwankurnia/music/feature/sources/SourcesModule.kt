package com.iwankurnia.music.feature.sources

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.NasSource
import com.iwankurnia.music.core.data.ScanRegistry
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.player.MediaSources
import com.iwankurnia.music.feature.sources.downloads.Downloads
import com.iwankurnia.music.feature.sources.downloads.NetworkWatch
import com.iwankurnia.music.feature.sources.nas.NasClients
import com.iwankurnia.music.feature.sources.nas.RoutingDataSource
import com.iwankurnia.music.feature.sources.scan.NasScanner
import com.iwankurnia.music.feature.sources.shares.FilesShares
import com.iwankurnia.music.feature.sources.shares.SharesStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** Called once from MusicApp.onCreate: the sources track's start-up wiring. */
object SourcesModule {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @OptIn(FlowPreview::class)
    fun install(app: Application) {
        NasClients.init(app)
        Downloads.init(app)
        DownloadService.ensureChannel(app)

        // The player opens every song through this: downloaded copies, nas://, then Media3's own.
        MediaSources.factory = { ctx -> RoutingDataSource.Factory(ctx) { uri -> Downloads.fileForUri(uri) } }

        ScanRegistry.extra += NasScanner

        Hooks.downloadSongs = { ctx, songs -> Downloads.enqueue(ctx, songs) }
        Hooks.removeDownloads = { ctx, ids -> Downloads.remove(ctx, ids) }
        Hooks.downloadedFile = { id -> Downloads.fileFor(id) }
        Hooks.openNas = { _, uri -> openNas(uri) }
        Hooks.writeNas = { _, uri, file -> writeNas(uri, file) }
        com.iwankurnia.music.core.ui.RemoteArt.cached = { ctx, url -> com.iwankurnia.music.feature.sources.radio.Favicons.get(ctx, url) }
        Hooks.nasName = { id -> FilesShares.find(id)?.name ?: SourcesPrefs.name(app, id) }
        ScanRegistry.nasSources = { ctx -> nasSources(ctx) }

        // A share added in Files while Music runs goes into the library and gets scanned.
        FilesShares.onNewShares = { ctx, ids ->
            scope.launch { if (SettingsStore.get(ctx).onboarded) NasScanner.rescan(ctx, ids.toSet()) }
        }
        FilesShares.register(app)
        scope.launch {
            FilesShares.status.collect { s -> if (s is SharesStatus.Ready) NasClients.prune(s.shares.map { it.id }.toSet()) }
        }

        // Downloads start again when a usable network comes back (while Music is open: Android 12+
        // refuses a foreground service started from the background), and whenever Music comes back
        // to the foreground, which also covers the first start.
        NetworkWatch.onChange = { Downloads.kick(app) }
        NetworkWatch.register(app)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                scope.launch { Downloads.kick(app) }
            }
        })

        // "Keep playlists in sync": after library changes settle, queue new songs of kept playlists.
        scope.launch {
            Library.ticks.drop(1).debounce(3_000).collect { runCatching { Downloads.syncPlaylists(app) } }
        }
    }

    private suspend fun openNas(uri: String): InputStream = withContext(Dispatchers.IO) {
        val (client, path) = NasClients.resolve(uri)
        client.openRead(path)
    }

    /** Writes over the share (temp name, then rename) and keeps a downloaded copy the same. */
    private suspend fun writeNas(uri: String, file: File) = withContext(Dispatchers.IO) {
        val (client, path) = NasClients.resolve(uri)
        client.upload(path, file)
        Downloads.fileForUri(uri)?.let { copy -> runCatching { file.copyTo(copy, overwrite = true) } }
        Unit
    }

    /** Welcome's list: "From Files · SMB · /Music · 612 songs". */
    private suspend fun nasSources(context: Context): List<NasSource> {
        val status = FilesShares.refresh(context)
        val shares = (status as? SharesStatus.Ready)?.shares ?: return emptyList()
        val counts = withContext(Dispatchers.IO) { songCounts() }
        return shares.map { s ->
            val n = counts[s.id] ?: 0
            val songs = when (n) { 0 -> ""; 1 -> " · 1 song"; else -> " · ${String.format(java.util.Locale.UK, "%,d", n)} songs" }
            NasSource(s.id, s.name, "From Files · ${s.protocol.label} · ${s.displayPath}$songs")
        }
    }

    /** Songs per share in the library. */
    fun songCounts(): Map<String, Int> =
        Library.db.rawQuery("SELECT source_id, COUNT(*) FROM songs WHERE source = 'NAS' AND hidden = 0 GROUP BY source_id", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1)) }
        }
}
