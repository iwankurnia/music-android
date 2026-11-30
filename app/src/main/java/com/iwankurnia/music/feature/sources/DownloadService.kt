package com.iwankurnia.music.feature.sources

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.iwankurnia.music.MainActivity
import com.iwankurnia.music.R
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.feature.sources.downloads.DlEvent
import com.iwankurnia.music.feature.sources.downloads.DlState
import com.iwankurnia.music.feature.sources.downloads.DownloadMachine
import com.iwankurnia.music.feature.sources.downloads.DownloadPolicy
import com.iwankurnia.music.feature.sources.downloads.Downloads
import com.iwankurnia.music.feature.sources.downloads.NetworkWatch
import com.iwankurnia.music.feature.sources.nas.NasClients
import com.iwankurnia.music.feature.sources.shares.FilesShares
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Downloads NAS songs for offline play, one at a time, in the foreground with a progress
 * notification. Transfers resume where a part file left off (positioned reads, an HTTP range on
 * WebDAV). With "Only on Wi-Fi" on, it stops on a metered network and starts again from
 * [NetworkWatch] when Wi-Fi is back.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    @Volatile private var current: Song? = null

    /** Android stopped the dataSync time allowance: the loop takes no new song. */
    @Volatile private var timedOut = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        val first = notification(getString(R.string.app_name), "Getting ready to download", 0, 0)
        runCatching { startForeground(NOTIFICATION_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) }
            .onFailure {
                stopSelf()
                return START_NOT_STICKY
            }
        if (intent?.action == ACTION_PAUSE_ALL) {
            scope.launch {
                val ids = Downloads.items().filter { it.state == DlState.QUEUED || it.state == DlState.RUNNING }.map { it.songId }
                Downloads.pause(ids).join()
            }
        }
        if (loop?.isActive != true) loop = scope.launch { run() }
        return START_NOT_STICKY
    }

    private suspend fun run() {
        try {
            if (FilesShares.current().isEmpty()) runCatching { FilesShares.refresh(this) }
            while (!timedOut) {
                val verdict = DownloadPolicy.verdict(
                    NetworkWatch.now(this).connected, NetworkWatch.now(this).metered, SettingsStore.get(this).downloadsWifiOnly,
                )
                if (verdict != DownloadPolicy.Verdict.GO) {
                    Downloads.setWaiting(DownloadPolicy.label(verdict))
                    break
                }
                Downloads.setWaiting(null)
                val id = Downloads.nextQueued() ?: break
                transfer(id)
            }
        } finally {
            current = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun transfer(id: Long) {
        val song = Library.song(id) ?: run {
            Downloads.apply(id, DlEvent.REMOVE)
            return
        }
        current = song
        Downloads.stopRequests -= id
        Downloads.apply(id, DlEvent.START)
        val dir = Downloads.dir(this)
        val name = Downloads.fileName(id, song)
        val part = File(dir, "$name.part")
        val target = File(dir, name)
        val left = Downloads.queuedCount()
        try {
            val (client, path) = NasClients.resolve(song.uri)
            client.openRandom(path, song.size.takeIf { it > 0 } ?: -1).use { reader ->
                val total = reader.length
                val start = DownloadMachine.resumeFrom(if (part.isFile) part.length() else 0L, total)
                if (start == 0L) part.delete()
                Downloads.apply(id, DlEvent.START) { put("total", total) }
                FileOutputStream(part, start > 0).use { out ->
                    val buf = ByteArray(BUFFER)
                    var pos = start
                    var lastShown = 0L
                    while (pos < total) {
                        if (id in Downloads.stopRequests) {
                            Downloads.stopRequests -= id
                            // Paused (its state already says so), removed, or the service timed out
                            // (already back in the queue): keep the part for a resume.
                            Library.db.execSQL("UPDATE downloads SET bytes = ? WHERE song_id = ?", arrayOf<Any>(pos, id))
                            Downloads.progress.value = Downloads.progress.value - id
                            return
                        }
                        val n = reader.read(pos, buf, 0, minOf(BUFFER.toLong(), total - pos).toInt())
                        if (n < 0) throw IOException("${song.title} ended early on the share.")
                        out.write(buf, 0, n)
                        pos += n
                        val now = System.currentTimeMillis()
                        if (now - lastShown > 400) {
                            lastShown = now
                            Downloads.progress.value = Downloads.progress.value + (id to pos)
                            show(song, left, pos, total)
                        }
                    }
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) throw IOException("Couldn't save ${song.title} on the phone.")
                Downloads.finished(id, song.uri, target)
            }
        } catch (e: Exception) {
            Downloads.progress.value = Downloads.progress.value - id
            // Timed out: onTimeout already put it back in the queue.
            if (timedOut) return
            val net = NetworkWatch.now(this)
            if (!net.connected) {
                // The network went away: back in the queue, the part file kept.
                Downloads.apply(id, DlEvent.INTERRUPT) { put("bytes", if (part.isFile) part.length() else 0L) }
            } else {
                val message = e.message?.takeIf { it.isNotBlank() } ?: "Couldn't download ${song.title}."
                Downloads.apply(id, DlEvent.FAIL) {
                    put("error", message)
                    put("bytes", if (part.isFile) part.length() else 0L)
                }
            }
        }
    }

    private fun show(song: Song, left: Int, bytes: Long, total: Long) {
        val title = "Downloading ${song.title}"
        val text = if (left > 1) "$left songs to go" else "Last song"
        val pct = if (total > 0) ((bytes * 100) / total).toInt() else 0
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(title, text, pct, 100))
    }

    private fun notification(title: String, text: String, progress: Int, max: Int): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pause = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_music)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(max, progress, max == 0)
            .addAction(0, "Pause", pause)
            .build()
    }

    /**
     * Android 15+ gives dataSync services about six hours a day. When that runs out the song being
     * copied goes back in the queue (its part file kept) and the service stops at once; the queue
     * carries on the next time Music is open.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        timedOut = true
        current?.let { song ->
            Downloads.stopRequests += song.id
            runCatching {
                val part = File(Downloads.dir(this), Downloads.fileName(song.id, song) + ".part")
                Downloads.apply(song.id, DlEvent.INTERRUPT) { put("bytes", if (part.isFile) part.length() else 0L) }
            }
            Downloads.progress.value = Downloads.progress.value - song.id
        }
        loop?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "downloads"
        const val NOTIFICATION_ID = 4107
        const val ACTION_PAUSE_ALL = "com.iwankurnia.music.action.PAUSE_DOWNLOADS"
        private const val BUFFER = 128 * 1024

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL) != null) return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Songs being copied from your network shares"
                    setShowBadge(false)
                },
            )
        }
    }
}
