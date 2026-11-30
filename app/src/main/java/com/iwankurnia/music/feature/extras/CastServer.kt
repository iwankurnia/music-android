package com.iwankurnia.music.feature.extras

import android.content.Context
import android.net.Uri
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.core.model.Song
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.SecureRandom
import java.util.Base64

/**
 * Serves the song a renderer plays, from the phone, on the Wi-Fi address only. Every path starts
 * with a random token made for this session, and only songs handed to [publish] are served:
 * `/<token>/song/<id>.<ext>` and `/<token>/art/<id>.jpg`. Byte ranges are honoured so the
 * renderer can seek.
 */
class CastServer(private val context: Context, host: String) : NanoHTTPD(host, 0) {
    private val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(18).also { SecureRandom().nextBytes(it) })
    private val published = LinkedHashMap<Long, Song>()
    private val address = host

    val port: Int get() = listeningPort

    /** The URL of [song] for the renderer (and keeps a few recent songs served for its buffer). */
    @Synchronized
    fun publish(song: Song): Published {
        published.remove(song.id)
        published[song.id] = song
        while (published.size > 4) published.remove(published.keys.first())
        val mime = Didl.mime(song.mime, song.fileName)
        val base = "http://$address:$port/$token"
        val art = song.artPath?.takeIf { File(it).isFile }?.let { "$base/art/${song.id}.jpg" }
        return Published("$base/song/${song.id}.${Didl.extension(mime)}", mime, art)
    }

    data class Published(val url: String, val mime: String, val artUrl: String?)

    @Synchronized
    private fun find(id: Long): Song? = published[id]

    override fun serve(session: IHTTPSession): Response = try {
        route(session)
    } catch (e: Exception) {
        text(Response.Status.INTERNAL_ERROR, "Couldn't read the song.")
    }

    private fun route(s: IHTTPSession): Response {
        val parts = s.uri.trim('/').split('/')
        if (parts.size != 3 || parts[0] != token) return text(Response.Status.NOT_FOUND, "Not here.")
        val id = parts[2].substringBefore('.').toLongOrNull() ?: return text(Response.Status.NOT_FOUND, "Not here.")
        val song = find(id) ?: return text(Response.Status.NOT_FOUND, "Not here.")
        return when (parts[1]) {
            "song" -> song(s, song)
            "art" -> art(song)
            else -> text(Response.Status.NOT_FOUND, "Not here.")
        }
    }

    private fun art(song: Song): Response {
        val f = song.artPath?.let(::File)?.takeIf { it.isFile } ?: return text(Response.Status.NOT_FOUND, "No art.")
        return newFixedLengthResponse(Response.Status.OK, "image/jpeg", FileInputStream(f), f.length())
    }

    private fun song(s: IHTTPSession, song: Song): Response {
        val mime = Didl.mime(song.mime, song.fileName)
        val src = open(song)
        val length = src.length
        val response = if (length <= 0) {
            // Unknown size (a share that doesn't say): stream it whole.
            newChunkedResponse(Response.Status.OK, mime, src.stream)
        } else {
            when (val r = Ranges.parse(s.headers["range"], length)) {
                Ranges.Result.Unsatisfiable -> {
                    src.stream.close()
                    newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "").apply {
                        addHeader("Content-Range", "bytes */$length")
                    }
                }
                Ranges.Result.Full -> newFixedLengthResponse(Response.Status.OK, mime, src.stream, length)
                is Ranges.Result.Part -> {
                    skipFully(src.stream, r.start)
                    newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, mime, src.stream, r.length).apply {
                        addHeader("Content-Range", "bytes ${r.start}-${r.end}/$length")
                    }
                }
            }
        }
        response.addHeader("Accept-Ranges", "bytes")
        response.addHeader("transferMode.dlna.org", "Streaming")
        response.addHeader("contentFeatures.dlna.org", "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000")
        return response
    }

    private class Source(val stream: InputStream, val length: Long)

    /** Downloaded copy first, then the song's own uri: file://, content:// or nas://. */
    private fun open(song: Song): Source {
        Hooks.downloadedFile(song.id)?.takeIf { it.isFile }?.let { return Source(FileInputStream(it), it.length()) }
        val uri = song.uri
        return when {
            uri.startsWith("file://") -> {
                val f = File(Uri.parse(uri).path ?: error("Bad path"))
                Source(FileInputStream(f), f.length())
            }
            uri.startsWith("content://") -> {
                val afd = context.contentResolver.openAssetFileDescriptor(Uri.parse(uri), "r") ?: error("Not readable")
                val len = afd.length.takeIf { it >= 0 } ?: afd.parcelFileDescriptor.statSize
                Source(afd.createInputStream(), len)
            }
            NasUri.isNas(uri) -> Source(runBlocking { Hooks.openNas(context, uri) }, song.size)
            uri.startsWith("/") -> File(uri).let { Source(FileInputStream(it), it.length()) }
            else -> error("Can't serve $uri")
        }
    }

    private fun skipFully(input: InputStream, n: Long) {
        var left = n
        val buf = ByteArray(64 * 1024)
        while (left > 0) {
            val skipped = input.skip(left)
            if (skipped > 0) {
                left -= skipped
                continue
            }
            // Some streams won't skip: read and drop.
            val r = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (r < 0) break
            left -= r
        }
    }

    private fun text(status: Response.Status, msg: String) = newFixedLengthResponse(status, "text/plain; charset=utf-8", msg)
}
