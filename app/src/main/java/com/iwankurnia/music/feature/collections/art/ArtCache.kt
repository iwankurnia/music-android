package com.iwankurnia.music.feature.collections.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.ScanRegistry
import com.iwankurnia.music.core.data.SettingsStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Album art files in `filesDir/art/<hash>.jpg`, the cache every screen reads through Song.artPath. */
object ArtCache {
    fun dir(context: Context) = File(context.filesDir, "art").apply { mkdirs() }

    fun hash(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /**
     * Stores [jpeg] for [key] under a fresh name (so image caches never show the old picture) and
     * returns its path.
     */
    fun store(context: Context, key: String, jpeg: ByteArray): String {
        val f = File(dir(context), hash(key + ":" + System.nanoTime()) + ".jpg")
        f.writeBytes(jpeg)
        return f.absolutePath
    }

    /** Any picture as a JPEG no larger than [max] px on its long side, or null when it is not an image. */
    fun normalise(bytes: ByteArray, max: Int = 1200): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val long = maxOf(bmp.width, bmp.height)
        val scaled = if (long > max) {
            val f = max.toFloat() / long
            Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
        } else bmp
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }

    /** Width and height of a JPEG (tags with pictures want them). */
    fun size(jpeg: ByteArray): Pair<Int, Int> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        return o.outWidth to o.outHeight
    }
}

/**
 * The background pass that finds art for albums that have none: only while "Find missing album
 * art" is on, never on a metered network, one album at a time (MusicBrainz's one request a second
 * holds), and each album is tried at most once a month.
 */
object MissingArtPass {
    private val running = Mutex()
    private const val RETRY_MS = 30L * 24 * 60 * 60 * 1000
    private const val PER_RUN = 150

    fun install(context: Context, scope: CoroutineScope) {
        scope.launch {
            delay(20_000)
            run(context)
            // Again after every finished scan (new albums may have arrived).
            ScanRegistry.state.map { it.finishedAt }.distinctUntilChanged().collect { at -> if (at > 0) run(context) }
        }
    }

    private fun unmetered(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !cm.isActiveNetworkMetered
    }

    suspend fun run(context: Context) {
        if (!running.tryLock()) return
        try {
            val prefs = context.getSharedPreferences("art_pass", Context.MODE_PRIVATE)
            val albums = Library.db.rawQuery(
                """SELECT album_key, MAX(album), COALESCE(NULLIF(MAX(album_artist), ''), MAX(artist)) FROM songs
                   WHERE hidden = 0 AND album_key != '' AND album != '' GROUP BY album_key HAVING MAX(art_path) IS NULL""",
                null,
            ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1), c.getString(2) ?: "")) } }
            val now = System.currentTimeMillis()
            var done = 0
            for ((key, album, artist) in albums) {
                if (done >= PER_RUN) break
                // Without a real album and artist the search only finds a stranger's cover (a folder
                // name such as "Download" taken for an album).
                if (album.isBlank() || artist.isBlank() || artist.equals("<unknown>", ignoreCase = true)) continue
                if (!SettingsStore.flow(context).first().artOnline || !unmetered(context)) break
                val pk = ArtCache.hash(key)
                if (now - prefs.getLong(pk, 0) < RETRY_MS) continue
                prefs.edit().putLong(pk, now).apply()
                done++
                runCatching { fetch(context, key, album, artist) }
            }
        } finally {
            running.unlock()
        }
    }

    private suspend fun fetch(context: Context, key: String, album: String, artist: String) {
        val best = CoverLookup.searchReleases(album, artist, 5).filter { it.score >= 90 }.take(3)
        for (r in best) {
            val img = CoverLookup.frontCover(r.id) ?: continue
            val tmp = File(context.cacheDir, "art-pass.jpg")
            CoverLookup.download(img.midUrl, tmp)
            val jpeg = ArtCache.normalise(tmp.readBytes(), 600) ?: continue
            tmp.delete()
            val path = ArtCache.store(context, key, jpeg)
            Library.db.execSQL("UPDATE songs SET art_path = ? WHERE album_key = ? AND art_path IS NULL", arrayOf<Any>(path, key))
            Library.changed()
            return
        }
    }
}
