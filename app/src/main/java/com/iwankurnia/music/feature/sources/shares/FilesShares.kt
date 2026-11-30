package com.iwankurnia.music.feature.sources.shares

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.feature.sources.SourcesPrefs
import com.iwankurnia.music.feature.sources.nas.NasProtocol
import com.iwankurnia.music.feature.sources.nas.NasShare
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Names in Files' shares contract (files-android docs/SHARES_PROVIDER.md, version 1). */
object SharesContract {
    const val FILES_PACKAGE = "com.iwankurnia.files"
    const val AUTHORITY = "com.iwankurnia.files.shares"
    const val PATH_LOCATIONS = "locations"
    const val ACTION_ADD_LOCATION = "com.iwankurnia.files.action.ADD_LOCATION"
    const val EXTRA_LOCATION_ID = "location_id"
    const val GET_FILES_URL = "https://github.com/iwankurnia/files-android/releases/latest"

    const val METHOD_INFO = "info"
    const val RESULT_OK = "ok"
    const val RESULT_VERSION = "version"
    const val RESULT_ENABLED = "enabled"
    const val RESULT_COUNT = "count"

    const val OFF_MESSAGE = "Music's access to your network shares is turned off in Files: Settings → Network and PC."

    val COLUMNS = arrayOf(
        "id", "name", "protocol", "host", "port", "share", "path", "root_path", "user", "auth",
        "password", "private_key", "key_name", "passphrase", "https", "pinned_cert_sha256", "host_key_fingerprint",
    )
}

/** What Music knows about Files' shares right now. */
sealed interface SharesStatus {
    data object Loading : SharesStatus
    /** Files isn't installed. */
    data object Missing : SharesStatus
    /** Files is installed but older than 1.0.10 (no shares provider). */
    data object TooOld : SharesStatus
    /** The user switched Music's access off in Files. */
    data class Off(val message: String) : SharesStatus
    /** Files answered with something unexpected (a different signing key, say). */
    data class Failed(val message: String) : SharesStatus
    /** The list; empty = no shares saved in Files yet. */
    data class Ready(val shares: List<NasShare>) : SharesStatus
}

/** Turns one provider row into a [NasShare]; [get] reads a column by name (null when absent). */
object SharesRows {
    fun share(get: (String) -> String?): NasShare? {
        val id = get("id")?.takeIf { it.isNotBlank() } ?: return null
        val protocol = runCatching { NasProtocol.valueOf(get("protocol").orEmpty().uppercase()) }.getOrNull() ?: return null
        val path = get("path").orEmpty()
        val root = get("root_path")?.takeIf { it.isNotBlank() } ?: if (protocol == NasProtocol.WEBDAV) "/" else path.ifBlank { "/" }
        return NasShare(
            id = id,
            name = get("name").orEmpty().ifBlank { get("host").orEmpty() },
            protocol = protocol,
            host = get("host").orEmpty(),
            port = get("port")?.toIntOrNull() ?: defaultPort(protocol, get("https") == "1"),
            share = get("share").orEmpty(),
            path = path,
            rootPath = root,
            user = get("user").orEmpty(),
            auth = get("auth").orEmpty().ifBlank { "none" },
            password = get("password").orEmpty(),
            privateKey = get("private_key").orEmpty(),
            keyName = get("key_name").orEmpty(),
            passphrase = get("passphrase").orEmpty(),
            https = get("https") == "1",
            pinnedCertSha256 = get("pinned_cert_sha256").orEmpty(),
            hostKeyFingerprint = get("host_key_fingerprint").orEmpty(),
        )
    }

    fun defaultPort(p: NasProtocol, https: Boolean): Int = when (p) {
        NasProtocol.SMB -> 445
        NasProtocol.SFTP -> 22
        NasProtocol.WEBDAV -> if (https) 443 else 80
    }

    /** Ids seen for the first time: they go into the library by default. */
    fun newlySeen(current: List<String>, seen: Set<String>): List<String> = current.filter { it !in seen }
}

/**
 * The client side of Files' shares provider. Keeps [status] current: refreshed on start, when Files
 * notifies a change on `locations`, and when Files is installed, updated or removed. Secrets stay
 * in memory only.
 */
object FilesShares {
    private val baseUri: Uri = Uri.parse("content://${SharesContract.AUTHORITY}")
    val locationsUri: Uri = Uri.parse("content://${SharesContract.AUTHORITY}/${SharesContract.PATH_LOCATIONS}")

    private val _status = MutableStateFlow<SharesStatus>(SharesStatus.Loading)
    val status: StateFlow<SharesStatus> = _status

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    @Volatile private var registered = false

    /** Called after each refresh with the ids that appeared for the first time. */
    @Volatile var onNewShares: (Context, List<String>) -> Unit = { _, _ -> }

    fun current(): List<NasShare> = (status.value as? SharesStatus.Ready)?.shares.orEmpty()

    fun find(id: String): NasShare? = current().firstOrNull { it.id == id }

    fun register(context: Context) {
        if (registered) return
        registered = true
        val app = context.applicationContext
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scope.launch { refresh(app) }
            }
        }
        runCatching { app.contentResolver.registerContentObserver(locationsUri, true, observer) }
        val packages = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.data?.schemeSpecificPart == SharesContract.FILES_PACKAGE) scope.launch { refresh(app) }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        runCatching { ContextCompat.registerReceiver(app, packages, filter, ContextCompat.RECEIVER_EXPORTED) }
        scope.launch { refresh(app) }
    }

    fun refreshAsync(context: Context) {
        val app = context.applicationContext
        scope.launch { refresh(app) }
    }

    /** Asks Files again; returns (and publishes) the new status. */
    suspend fun refresh(context: Context): SharesStatus = withContext(Dispatchers.IO) {
        lock.withLock {
            val s = read(context)
            _status.value = s
            if (s is SharesStatus.Ready) {
                SourcesPrefs.rememberNames(context, s.shares.associate { it.id to it.name })
                val seen = SourcesPrefs.seenShares(context)
                val fresh = SharesRows.newlySeen(s.shares.map { it.id }, seen)
                if (fresh.isNotEmpty()) {
                    SettingsStore.update(context) { NasInclusion.includeNew(it, fresh) }
                    SourcesPrefs.setSeenShares(context, seen + fresh)
                    runCatching { onNewShares(context, fresh) }
                }
            }
            s
        }
    }

    private fun read(context: Context): SharesStatus {
        val pm = context.packageManager
        try {
            pm.getPackageInfo(SharesContract.FILES_PACKAGE, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return SharesStatus.Missing
        }
        val info = try {
            context.contentResolver.call(baseUri, SharesContract.METHOD_INFO, null, null)
        } catch (e: IllegalArgumentException) {
            return SharesStatus.TooOld
        } catch (e: SecurityException) {
            return SharesStatus.Failed(
                "Files won't share its logins with this copy of Music. Install Music and Files from the same place, so they're signed alike.",
            )
        } catch (e: Exception) {
            return SharesStatus.Failed("Files didn't answer. Open Files once, then come back.")
        } ?: return SharesStatus.TooOld
        if (!info.getBoolean(SharesContract.RESULT_OK, false)) return SharesStatus.TooOld
        if (!info.getBoolean(SharesContract.RESULT_ENABLED, true)) return SharesStatus.Off(SharesContract.OFF_MESSAGE)
        return try {
            val cursor = context.contentResolver.query(locationsUri, SharesContract.COLUMNS, null, null, null)
                ?: return SharesStatus.Failed("Files didn't answer. Open Files once, then come back.")
            cursor.use { SharesStatus.Ready(rows(it)) }
        } catch (e: IllegalStateException) {
            SharesStatus.Off(e.message?.takeIf { it.isNotBlank() } ?: SharesContract.OFF_MESSAGE)
        } catch (e: SecurityException) {
            SharesStatus.Failed("Files won't share its logins with this copy of Music. Install Music and Files from the same place, so they're signed alike.")
        } catch (e: IllegalArgumentException) {
            SharesStatus.TooOld
        } catch (e: Exception) {
            // Anything else the provider throws (a dead process, a bad row): never crash a refresh.
            SharesStatus.Failed("Files didn't answer. Open Files once, then come back.")
        }
    }

    private fun rows(c: Cursor): List<NasShare> = buildList {
        while (c.moveToNext()) {
            SharesRows.share { col ->
                val i = c.getColumnIndex(col)
                if (i < 0 || c.isNull(i)) null else c.getString(i)
            }?.let(::add)
        }
    }

    /** Files' Add a location screen, or the edit screen for [locationId]. False when Files can't open it. */
    fun openAddLocation(context: Context, locationId: String? = null): Boolean = runCatching {
        val intent = Intent(SharesContract.ACTION_ADD_LOCATION).setPackage(SharesContract.FILES_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (locationId != null) intent.putExtra(SharesContract.EXTRA_LOCATION_ID, locationId)
        context.startActivity(intent)
    }.isSuccess

    /** Files' own start screen (for its Settings switch). */
    fun openFiles(context: Context): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(SharesContract.FILES_PACKAGE) ?: return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    /** The latest Files release on GitHub, in the browser. */
    fun getFiles(context: Context) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SharesContract.GET_FILES_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
