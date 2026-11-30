package com.iwankurnia.music.feature.sources.scan

import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.feature.sources.nas.NasPaths

/** What the NAS scan reads and how it names things. Pure, so the tests cover it. */
object ScanRules {
    /** Audio the player can play. WMA is left out on purpose (Android can't decode it). */
    val AUDIO = setOf("mp3", "flac", "m4a", "m4b", "aac", "alac", "ogg", "oga", "opus", "wav", "aif", "aiff")

    fun isAudio(name: String): Boolean = !name.startsWith("._") && NasPaths.extension(name) in AUDIO

    /** Folders never walked: hidden ones, NAS housekeeping (Synology, QNAP, Windows, macOS). */
    fun skipFolder(name: String): Boolean =
        name.startsWith(".") || name.startsWith("@") || name.startsWith("#") || name.startsWith("$") ||
            name.equals("System Volume Information", true) || name.equals("lost+found", true)

    /** Same rule as the library track: lower-cased (album artist, else artist) + "|" + lower-cased album. */
    fun albumKey(albumArtist: String, artist: String, album: String): String =
        albumArtist.ifBlank { artist }.trim().lowercase() + "|" + album.trim().lowercase()

    /**
     * Folders left out in Folders ("<source>:<sourceId>:<folder>"): [folder] is out when it is one
     * of them or inside one. An entry with an empty folder leaves out the whole source.
     */
    fun isExcluded(excluded: Set<String>, source: SourceKind, sourceId: String, folder: String): Boolean {
        val prefix = "${source.name}:$sourceId:"
        return excluded.any { e ->
            if (!e.startsWith(prefix)) return@any false
            val f = e.removePrefix(prefix).trim('/')
            f.isEmpty() || folder == f || folder.startsWith("$f/")
        }
    }

    /** "3/12" → 3, "07" → 7, "" → 0. */
    fun number(s: String?): Int = s?.trim()?.substringBefore('/')?.trim()?.toIntOrNull() ?: 0

    /** "2019", "2019-04-02", "20190402T000000.000Z" → 2019; nonsense → 0. */
    fun year(s: String?): Int {
        val m = Regex("(\\d{4})").find(s ?: "") ?: return 0
        val y = m.value.toInt()
        return if (y in 1000..2999) y else 0
    }

    /** ID3 genre codes: "(17)Rock" → "Rock", "(17)" → "Rock"; plain names stay. */
    fun genre(s: String?): String {
        val t = s?.trim().orEmpty()
        val code = Regex("^\\((\\d+)\\)(.*)$").find(t) ?: return t.toIntOrNull()?.let { ID3_GENRES.getOrNull(it) } ?: t
        val rest = code.groupValues[2].trim()
        return rest.ifEmpty { ID3_GENRES.getOrNull(code.groupValues[1].toInt()) ?: "" }
    }

    /** A title from the file name when the tags have none: "01 - Gold Coast.flac" → "Gold Coast". */
    fun titleFromFile(name: String): String {
        val base = NasPaths.baseName(name)
        val stripped = base.replace(Regex("^\\s*(\\d{1,2}[-.])?\\d{1,3}(\\s*[-–._)]\\s*|\\s+)"), "").trim()
        return stripped.ifEmpty { base }
    }

    /** A track number from the file name: "01 - Gold.flac" → 1, "1-03 Gold.flac" → 3. */
    fun trackFromFile(name: String): Int {
        val m = Regex("^\\s*(?:\\d{1,2}-)?(\\d{1,3})\\b").find(NasPaths.baseName(name)) ?: return 0
        return m.groupValues[1].toInt()
    }

    /** The `.lrc` beside a song ("Gold.flac" → "Gold.lrc", any case), or null. */
    fun lrcFor(songName: String, namesInFolder: Collection<String>): String? {
        val want = NasPaths.baseName(songName).lowercase() + ".lrc"
        return namesInFolder.firstOrNull { it.lowercase() == want }
    }

    private val COVER_NAMES = listOf("cover", "folder", "front", "album", "albumart")

    /** A cover image in the folder, best name first, or null. */
    fun coverIn(namesInFolder: Collection<String>): String? {
        val images = namesInFolder.filter { NasPaths.extension(it) in setOf("jpg", "jpeg", "png", "webp") }
        return COVER_NAMES.firstNotNullOfOrNull { n -> images.firstOrNull { NasPaths.baseName(it).equals(n, true) } }
    }

    fun mimeFor(name: String): String = when (NasPaths.extension(name)) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "m4a", "m4b", "aac", "alac" -> "audio/mp4"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"
        "wav" -> "audio/wav"
        "aif", "aiff" -> "audio/aiff"
        else -> "audio/*"
    }

    /** Artist from the folders when the tags have none: ".../Kite Radio/Monsoon Static" → "Kite Radio". */
    fun artistFromFolder(folder: String): String {
        val segs = NasPaths.segments(folder)
        return if (segs.size >= 2) segs[segs.size - 2] else ""
    }

    fun albumFromFolder(folder: String): String = NasPaths.segments(folder).lastOrNull() ?: ""

    private val ID3_GENRES = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz", "Metal", "New Age", "Oldies",
        "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks",
        "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance", "Classical", "Instrumental",
        "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise", "Alternative Rock", "Bass", "Soul", "Punk", "Space", "Meditative",
        "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic", "Pop-Folk",
        "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta", "Top 40", "Christian Rap", "Pop/Funk", "Jungle",
        "Native American", "Cabaret", "New Wave", "Psychedelic", "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal", "Acid Punk",
        "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
    )
}
