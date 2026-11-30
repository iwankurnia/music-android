package com.iwankurnia.music.feature.extras

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.iwankurnia.music.core.player.Outputs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * "Play on": finds speakers and TVs on the Wi-Fi (SSDP), and switches the player between the
 * phone and one of them by setting [Outputs.remote].
 */
object Cast {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var searchJob: Job? = null

    /** Renderers found on this Wi-Fi, in the order they answered. */
    val devices = MutableStateFlow<List<Renderer>>(emptyList())
    val searching = MutableStateFlow(false)
    /** Renderer id being connected to, for a spinner on its row. */
    val connecting = MutableStateFlow<String?>(null)
    /** A short message for the sheet (and a toast when the sheet is closed). */
    val message = MutableStateFlow<String?>(null)
    /** The renderer in use, or null for this phone. */
    val current = MutableStateFlow<DlnaOutput?>(null)

    fun onWifi(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /** Sends M-SEARCH three times and collects answers for about four seconds. */
    fun search(context: Context) {
        if (searchJob?.isActive == true) return
        val app = context.applicationContext
        if (!onWifi(app)) {
            message.value = "Connect to Wi-Fi to see speakers and TVs."
            return
        }
        message.value = null
        searchJob = scope.launch {
            searching.value = true
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wifi.createMulticastLock("music:ssdp").apply { setReferenceCounted(false) }
            val seen = HashSet<String>()
            try {
                lock.acquire()
                DatagramSocket(null).use { socket ->
                    socket.reuseAddress = true
                    socket.bind(InetSocketAddress(0))
                    socket.soTimeout = 400
                    val msg = Ssdp.search().toByteArray(Charsets.US_ASCII)
                    val group = InetAddress.getByName(Ssdp.ADDRESS)
                    val buf = ByteArray(4096)
                    val end = System.currentTimeMillis() + 4500
                    var sent = 0
                    var nextSend = 0L
                    while (System.currentTimeMillis() < end) {
                        if (sent < 3 && System.currentTimeMillis() >= nextSend) {
                            runCatching { socket.send(DatagramPacket(msg, msg.size, group, Ssdp.PORT)) }
                            sent++
                            nextSend = System.currentTimeMillis() + 700
                        }
                        val packet = DatagramPacket(buf, buf.size)
                        try {
                            socket.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            continue
                        }
                        val reply = Ssdp.parse(String(packet.data, 0, packet.length, Charsets.UTF_8)) ?: continue
                        if (!seen.add(reply.location)) continue
                        launch { describe(reply.location)?.let(::addDevice) }
                    }
                }
            } catch (e: Exception) {
                message.value = "Couldn't search this Wi-Fi: ${e.message ?: "network error"}"
            } finally {
                runCatching { lock.release() }
                // Give the last descriptions a moment.
                kotlinx.coroutines.delay(1200)
                searching.value = false
            }
        }
    }

    private fun addDevice(r: Renderer) {
        devices.update { list -> (list.filterNot { it.id == r.id } + r) }
    }

    private fun describe(location: String): Renderer? = runCatching {
        val req = Request.Builder().url(location).header("User-Agent", "Android UPnP/1.1 Music/1.0").build()
        UpnpClient.shared.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            DeviceDescription.parse(r.body?.string().orEmpty(), location)
        }
    }.getOrNull()

    /** Plays on [renderer]; null = back to this phone. */
    fun choose(context: Context, renderer: Renderer?) {
        val app = context.applicationContext
        if (renderer == null) {
            release(leavePlaying = false)
            message.value = null
            return
        }
        if (current.value?.renderer?.id == renderer.id) return
        connecting.value = renderer.id
        message.value = null
        scope.launch {
            try {
                val host = localAddressFor(renderer.host) ?: error("not on the same network")
                val server = CastServer(app, host).apply { start(fi.iki.elonen.NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
                val output = DlnaOutput(app, renderer, server) { out, reason -> lost(app, out, reason) }
                output.start()
                // Straight from one renderer to the next: the player hands over without the phone in between.
                val old = current.value
                current.value = output
                Outputs.remote.value = output
                old?.close()
            } catch (e: Exception) {
                message.value = "Couldn't connect to ${renderer.name}: ${e.message ?: "no answer"}"
            } finally {
                connecting.value = null
            }
        }
    }

    private fun release(leavePlaying: Boolean) {
        val old = current.value ?: return
        current.value = null
        // The player reads the last position from the old output when it sees null.
        if (Outputs.remote.value === old) Outputs.remote.value = null
        old.close(leavePlaying)
    }

    private fun lost(context: Context, output: DlnaOutput, reason: String) {
        if (current.value !== output) return
        release(leavePlaying = false)
        message.value = reason
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, reason, Toast.LENGTH_LONG).show() }
    }

    /** The phone's own address on the network that reaches [host] (no packet is sent). */
    private fun localAddressFor(host: String): String? {
        val viaRoute = runCatching {
            DatagramSocket().use { s ->
                s.connect(InetAddress.getByName(host), Ssdp.PORT)
                (s.localAddress as? Inet4Address)?.takeIf { !it.isAnyLocalAddress && !it.isLoopbackAddress }?.hostAddress
            }
        }.getOrNull()
        return viaRoute
    }

    // ---- this phone and Bluetooth ----

    /** Name of a connected Bluetooth (or hearing aid) output, or null. */
    fun bluetoothName(context: Context): String? {
        val am = context.getSystemService(AudioManager::class.java) ?: return null
        val bt = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID,
        )
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in bt }
            ?.productName?.toString()?.takeIf { it.isNotBlank() } ?: if (am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in bt }) "Bluetooth" else null
    }

    /** Music volume of the phone, 0..100. */
    fun phoneVolume(context: Context): Int {
        val am = context.getSystemService(AudioManager::class.java) ?: return 0
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    fun setPhoneVolume(context: Context, percent: Int) {
        val am = context.getSystemService(AudioManager::class.java) ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (percent.coerceIn(0, 100) * max + 50) / 100, 0)
    }
}
