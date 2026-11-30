package com.iwankurnia.music.feature.extras

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.player.RemoteOutput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** SOAP over HTTP to one renderer. Blocking; call off the main thread. */
class UpnpClient(private val http: OkHttpClient) {
    class SoapException(message: String) : IOException(message)

    fun call(service: UpnpService, action: String, envelope: String): String {
        val req = Request.Builder()
            .url(service.controlUrl)
            .header("SOAPACTION", Soap.actionHeader(service.type, action))
            .header("User-Agent", "Android UPnP/1.1 Music/1.0")
            .post(envelope.toByteArray(Charsets.UTF_8).toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw SoapException(Soap.fault(body) ?: "${action}: HTTP ${r.code}")
            return body
        }
    }

    companion object {
        val shared: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .writeTimeout(6, TimeUnit.SECONDS)
                .build()
        }
    }
}

/**
 * A DLNA/UPnP renderer as the player's [RemoteOutput]: the song is served from the phone by
 * [CastServer], the renderer is told where to fetch it, and its position and state are polled
 * once a second. Commands run one at a time in the order they were given.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DlnaOutput(
    private val context: Context,
    val renderer: Renderer,
    private val server: CastServer,
    /** The renderer stopped answering or refused to play: go back to the phone with [reason]. */
    private val onLost: (DlnaOutput, String) -> Unit,
) : RemoteOutput {
    override val name: String = renderer.name

    private val client = UpnpClient(UpnpClient.shared)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serial = Dispatchers.IO.limitedParallelism(1)
    private val watch = TransportWatch()
    private var poller: Job? = null

    @Volatile private var pos = 0L
    @Volatile private var playing = false
    @Volatile private var closed = false
    @Volatile private var commandAt = 0L

    /** For the sheet: the renderer's own volume (0..100), null until known. */
    val volume = MutableStateFlow<Int?>(null)
    /** For the sheet's subtitle: playing on the renderer right now. */
    val playingNow = MutableStateFlow(false)

    private val wifiLock: WifiManager.WifiLock? = runCatching {
        (context.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "music:cast").apply { setReferenceCounted(false) }
    }.getOrNull()
    private val wakeLock: PowerManager.WakeLock? = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "music:cast").apply { setReferenceCounted(false) }
    }.getOrNull()

    override val positionMs: Long get() = pos
    override val isPlaying: Boolean get() = playing
    @Volatile override var onEnded: (() -> Unit)? = null

    /** Reads the volume and starts watching the renderer. */
    fun start() {
        scope.launch(serial) {
            val rc = renderer.rendering ?: return@launch
            runCatching { client.call(rc, "GetVolume", Soap.getVolume(rc.type)) }.getOrNull()
                ?.let { Soap.value(it, "CurrentVolume")?.toIntOrNull() }?.let { volume.value = it.coerceIn(0, 100) }
        }
        poller = scope.launch { poll() }
    }

    private val av get() = renderer.avTransport

    private fun command(what: String, block: () -> Unit) {
        if (closed) return
        commandAt = System.currentTimeMillis()
        scope.launch(serial) {
            try {
                block()
            } catch (e: Exception) {
                if (!closed) lose("$name didn't $what: ${e.message ?: "no answer"}")
            }
        }
    }

    override fun play(song: Song, positionMs: Long) {
        pos = positionMs.coerceAtLeast(0)
        setPlaying(true)
        watch.commandedPlay()
        command("play the song") {
            val p = published(song)
            val meta = Didl.build(DidlItem(song.title, song.artist, song.album, p.url, p.mime, song.durationMs, song.size, p.artUrl))
            // Some renderers refuse a new URI while playing; a failed Stop is fine.
            runCatching { client.call(av, "Stop", Soap.stop(av.type)) }
            client.call(av, "SetAVTransportURI", Soap.setUri(av.type, p.url, meta))
            client.call(av, "Play", Soap.play(av.type))
            if (positionMs > 1500) {
                // Seeking only works once the renderer has the stream open.
                val until = System.currentTimeMillis() + 8000
                while (System.currentTimeMillis() < until) {
                    val st = runCatching { Soap.value(client.call(av, "GetTransportInfo", Soap.transportInfo(av.type)), "CurrentTransportState") }.getOrNull()
                    if (st.equals("PLAYING", true) || st.equals("PAUSED_PLAYBACK", true)) break
                    Thread.sleep(300)
                }
                runCatching { client.call(av, "Seek", Soap.seek(av.type, positionMs)) }
            }
        }
    }

    /**
     * Where the renderer fetches [song]: a radio stream (http/https) goes to the speaker as it is,
     * since [CastServer] only serves the phone's own files and shares; everything else is served
     * by [CastServer]. A station's logo still comes from the server when it is cached on the phone.
     */
    private fun published(song: Song): CastServer.Published {
        val p = server.publish(song)
        val uri = song.uri
        if (!uri.startsWith("http://", true) && !uri.startsWith("https://", true)) return p
        val art = p.artUrl ?: song.artPath?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        return CastServer.Published(uri, song.mime.ifBlank { "audio/mpeg" }, art)
    }

    override fun pause() {
        setPlaying(false)
        watch.commandedHalt()
        command("pause") { client.call(av, "Pause", Soap.pause(av.type)) }
    }

    override fun resume() {
        setPlaying(true)
        watch.commandedPlay()
        command("play") { client.call(av, "Play", Soap.play(av.type)) }
    }

    override fun seekTo(positionMs: Long) {
        pos = positionMs.coerceAtLeast(0)
        command("seek") { client.call(av, "Seek", Soap.seek(av.type, positionMs)) }
    }

    override fun stop() {
        setPlaying(false)
        watch.commandedHalt()
        command("stop") { client.call(av, "Stop", Soap.stop(av.type)) }
    }

    override fun setVolume(percent: Int) {
        val v = percent.coerceIn(0, 100)
        volume.value = v
        val rc = renderer.rendering ?: return
        if (closed) return
        scope.launch(serial) { runCatching { client.call(rc, "SetVolume", Soap.setVolume(rc.type, v)) } }
    }

    private fun setPlaying(on: Boolean) {
        playing = on
        playingNow.value = on
        if (on) {
            runCatching { wifiLock?.acquire() }
            runCatching { wakeLock?.acquire(4 * 60 * 60 * 1000L) }
        } else {
            runCatching { wifiLock?.release() }
            runCatching { wakeLock?.release() }
        }
    }

    private suspend fun poll() {
        var failures = 0
        while (scope.isActive && !closed) {
            delay(1000)
            // Don't read stale state straight after a command.
            if (System.currentTimeMillis() - commandAt < 700) continue
            try {
                val t = client.call(av, "GetTransportInfo", Soap.transportInfo(av.type))
                val state = Soap.value(t, "CurrentTransportState").orEmpty()
                val p = client.call(av, "GetPositionInfo", Soap.positionInfo(av.type))
                val rel = UpnpTime.parse(Soap.value(p, "RelTime"))
                val dur = UpnpTime.parse(Soap.value(p, "TrackDuration"))
                failures = 0
                if (closed) return
                when (watch.onPoll(state, rel, dur)) {
                    TransportWatch.Verdict.ENDED -> {
                        setPlaying(false)
                        withContext(Dispatchers.Main) { onEnded?.invoke() }
                    }
                    TransportWatch.Verdict.STOPPED_BY_DEVICE -> setPlaying(false)
                    TransportWatch.Verdict.NOTHING -> {
                        // Follow the device's own remote, but not while our last command settles.
                        val settled = System.currentTimeMillis() - commandAt > 3000
                        when (state.uppercase()) {
                            "PLAYING" -> if (!playing && settled) {
                                setPlaying(true)
                                watch.commandedPlay()
                            }
                            "PAUSED_PLAYBACK" -> if (playing && settled) setPlaying(false)
                        }
                    }
                }
                if (rel != null && rel >= 0 && (state.equals("PLAYING", true) || state.equals("PAUSED_PLAYBACK", true))) pos = rel
            } catch (e: Exception) {
                failures++
                if (failures >= 4) {
                    lose("Lost $name. Playing on this phone.")
                    return
                }
            }
        }
    }

    private fun lose(reason: String) {
        if (closed) return
        onLost(this, reason)
    }

    /** Stops the renderer (unless [leavePlaying]) and frees the server and locks. */
    fun close(leavePlaying: Boolean = false) {
        if (closed) return
        closed = true
        poller?.cancel()
        setPlaying(false)
        CoroutineScope(Dispatchers.IO).launch {
            if (!leavePlaying) runCatching { client.call(av, "Stop", Soap.stop(av.type)) }
            runCatching { server.stop() }
        }
        scope.cancel()
    }
}
