package com.iwankurnia.music.feature.sources

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How the last scan of one share went (shown under the share in Network shares). */
data class ShareScan(val finishedAt: Long = 0, val error: String? = null, val running: Boolean = false)

/**
 * The sources track's own small state, none of it secret: shares already seen (so new ones are
 * included once by default), names for when Files is out of reach, SSH host keys Music pinned
 * itself, and how each share's last scan went.
 */
object SourcesPrefs {
    private fun prefs(c: Context): SharedPreferences = c.applicationContext.getSharedPreferences("sources", Context.MODE_PRIVATE)

    private val scans = MutableStateFlow<Map<String, ShareScan>>(emptyMap())
    @Volatile private var scansLoaded = false

    fun seenShares(c: Context): Set<String> = prefs(c).getStringSet("seen_shares", emptySet()).orEmpty().toSet()

    fun setSeenShares(c: Context, ids: Set<String>) = prefs(c).edit().putStringSet("seen_shares", ids).apply()

    fun rememberNames(c: Context, names: Map<String, String>) {
        val p = prefs(c)
        val e = p.edit()
        names.forEach { (id, name) -> if (p.getString("name_$id", null) != name) e.putString("name_$id", name) }
        e.apply()
    }

    fun name(c: Context, id: String): String? = prefs(c).getString("name_$id", null)

    fun hostKey(c: Context, id: String): String? = prefs(c).getString("host_key_$id", null)

    fun setHostKey(c: Context, id: String, fingerprint: String) = prefs(c).edit().putString("host_key_$id", fingerprint).apply()

    fun scansFlow(c: Context): StateFlow<Map<String, ShareScan>> {
        loadScans(c)
        return scans
    }

    fun scan(c: Context, id: String): ShareScan {
        loadScans(c)
        return scans.value[id] ?: ShareScan()
    }

    fun setScan(c: Context, id: String, scan: ShareScan) {
        loadScans(c)
        scans.value = scans.value + (id to scan)
        prefs(c).edit()
            .putLong("scan_at_$id", scan.finishedAt)
            .putString("scan_error_$id", scan.error)
            .apply()
    }

    private fun loadScans(c: Context) {
        if (scansLoaded) return
        synchronized(this) {
            if (scansLoaded) return
            val p = prefs(c)
            scans.value = p.all.keys.filter { it.startsWith("scan_at_") }.associate { k ->
                val id = k.removePrefix("scan_at_")
                id to ShareScan(p.getLong(k, 0), p.getString("scan_error_$id", null))
            }
            scansLoaded = true
        }
    }
}
