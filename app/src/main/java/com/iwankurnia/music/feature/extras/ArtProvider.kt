package com.iwankurnia.music.feature.extras

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Album art for Android Auto (and other media browsers), which can't read the app's own files:
 * `content://com.iwankurnia.music.art/<path under files or cache>`. Read-only, images only, and
 * nothing outside the app's files and cache folders.
 */
class ArtProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read-only")
        val ctx = context ?: throw FileNotFoundException()
        val f = resolve(ctx, uri) ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = when (uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "com.iwankurnia.music.art"
        private val IMAGE = Regex(".*\\.(jpe?g|png|webp)$", RegexOption.IGNORE_CASE)

        /** The content uri of a cached art file, or null when it isn't one this provider serves. */
        fun uriFor(context: Context, artPath: String?): Uri? {
            if (artPath.isNullOrBlank() || artPath.startsWith("http")) return null
            val f = runCatching { File(artPath).canonicalFile }.getOrNull() ?: return null
            if (!f.name.matches(IMAGE)) return null
            for ((root, prefix) in roots(context)) {
                if (f.path.startsWith(root.path + File.separator)) {
                    val rel = f.path.removePrefix(root.path + File.separator).replace(File.separatorChar, '/')
                    return Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(prefix).apply {
                        rel.split('/').forEach { appendPath(it) }
                    }.build()
                }
            }
            return null
        }

        private fun roots(context: Context): List<Pair<File, String>> =
            listOf(context.filesDir.canonicalFile to "files", context.cacheDir.canonicalFile to "cache")

        private fun resolve(context: Context, uri: Uri): File? {
            val segs = uri.pathSegments
            if (segs.size < 2) return null
            val root = roots(context).firstOrNull { it.second == segs[0] }?.first ?: return null
            if (segs.drop(1).any { it == ".." || it == "." || it.isEmpty() }) return null
            val f = runCatching { File(root, segs.drop(1).joinToString(File.separator)).canonicalFile }.getOrNull() ?: return null
            if (!f.path.startsWith(root.path + File.separator) || !f.name.matches(IMAGE) || !f.isFile) return null
            return f
        }
    }
}
