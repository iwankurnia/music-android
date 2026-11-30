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
 * `content://com.iwankurnia.music.art/art/<file>` (album art, `files/art`) and
 * `content://com.iwankurnia.music.art/favicons/<file>` (station logos, `.img` files in `files/favicons`).
 * Read-only, images only, and nothing outside those two folders.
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
        "jpg", "jpeg" -> "image/jpeg"
        // Station logos (.img): whatever the site sent, so look at the first bytes.
        else -> context?.let { ctx -> resolve(ctx, uri)?.let { sniff(it) } } ?: "image/*"
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "com.iwankurnia.music.art"
        private val IMAGE = Regex(".*\\.(jpe?g|png|webp)$", RegexOption.IGNORE_CASE)

        private val LOGO = Regex(".*[.]img$", RegexOption.IGNORE_CASE)

        /** The content uri of a cached art file, or null when it isn't one this provider serves. */
        fun uriFor(context: Context, artPath: String?): Uri? {
            if (artPath.isNullOrBlank() || artPath.startsWith("http")) return null
            val f = runCatching { File(artPath).canonicalFile }.getOrNull() ?: return null
            for ((root, prefix) in roots(context)) {
                if (f.path.startsWith(root.path + File.separator) && served(prefix, f.name)) {
                    val rel = f.path.removePrefix(root.path + File.separator).replace(File.separatorChar, '/')
                    return Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(prefix).apply {
                        rel.split('/').forEach { appendPath(it) }
                    }.build()
                }
            }
            return null
        }

        /** Album art (`files/art`) and station logos (`files/favicons`); nothing else is served. */
        private fun roots(context: Context): List<Pair<File, String>> =
            listOf(File(context.filesDir, "art").canonicalFile to "art", File(context.filesDir, "favicons").canonicalFile to "favicons")

        private fun served(prefix: String, name: String): Boolean =
            name.matches(IMAGE) || (prefix == "favicons" && name.matches(LOGO))

        /** The image type from a file's first bytes; image/ * when it isn't one of the usual ones. */
        private fun sniff(f: File): String {
            val b = ByteArray(12)
            val n = runCatching { f.inputStream().use { s -> s.read(b) } }.getOrDefault(-1)
            if (n < 4) return "image/*"
            fun at(i: Int) = b[i].toInt() and 0xff
            return when {
                at(0) == 0xFF && at(1) == 0xD8 -> "image/jpeg"
                at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47 -> "image/png"
                at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46 -> "image/gif"
                n >= 12 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
                at(0) == 0x42 && at(1) == 0x4D -> "image/bmp"
                at(0) == 0 && at(1) == 0 && at(2) == 1 && at(3) == 0 -> "image/x-icon"
                else -> "image/*"
            }
        }

        private fun resolve(context: Context, uri: Uri): File? {
            val segs = uri.pathSegments
            if (segs.size < 2) return null
            val root = roots(context).firstOrNull { it.second == segs[0] }?.first ?: return null
            if (segs.drop(1).any { it == ".." || it == "." || it.isEmpty() }) return null
            val f = runCatching { File(root, segs.drop(1).joinToString(File.separator)).canonicalFile }.getOrNull() ?: return null
            if (!f.path.startsWith(root.path + File.separator) || !served(segs[0], f.name) || !f.isFile) return null
            return f
        }
    }
}
