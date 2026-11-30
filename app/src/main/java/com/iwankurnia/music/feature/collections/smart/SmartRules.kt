package com.iwankurnia.music.feature.collections.smart

import com.iwankurnia.music.core.model.SourceKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Smart playlist rules: what is stored in playlists.rules_json. The format belongs to the
 * collections track; other tracks read smart playlists through [SmartPlaylists.songs].
 */

/** What kind of value a field compares against; it decides the operators and the value picker. */
enum class ValueKind { TEXT, NUMBER, DAYS, BOOL, SOURCE, FORMAT }

enum class RuleField(val label: String, val kind: ValueKind) {
    TITLE("Title", ValueKind.TEXT),
    ARTIST("Artist", ValueKind.TEXT),
    ALBUM("Album", ValueKind.TEXT),
    ALBUM_ARTIST("Album artist", ValueKind.TEXT),
    GENRE("Genre", ValueKind.TEXT),
    YEAR("Year", ValueKind.NUMBER),
    ADDED("Added", ValueKind.DAYS),
    LAST_PLAYED("Last played", ValueKind.DAYS),
    PLAY_COUNT("Play count", ValueKind.NUMBER),
    SKIPS("Skips", ValueKind.NUMBER),
    FAVOURITE("Favourite", ValueKind.BOOL),
    SOURCE("Source", ValueKind.SOURCE),
    FORMAT("Format", ValueKind.FORMAT),
    BIT_DEPTH("Bit depth", ValueKind.NUMBER),
    /** Seconds. */
    DURATION("Length", ValueKind.NUMBER),
}

enum class RuleOp(val label: String) {
    IS("is"),
    IS_NOT("is not"),
    CONTAINS("contains"),
    NOT_CONTAINS("does not contain"),
    STARTS_WITH("starts with"),
    EQ("is"),
    NE("is not"),
    LT("less than"),
    GT("more than"),
    AT_LEAST("at least"),
    AT_MOST("at most"),
    BETWEEN("between"),
    WITHIN("within the last"),
    NOT_WITHIN("not within the last"),
    IS_TRUE("is true"),
    IS_FALSE("is false"),
    ;

    companion object {
        fun forKind(kind: ValueKind): List<RuleOp> = when (kind) {
            ValueKind.TEXT -> listOf(IS, IS_NOT, CONTAINS, NOT_CONTAINS, STARTS_WITH)
            ValueKind.NUMBER -> listOf(EQ, NE, LT, GT, AT_LEAST, AT_MOST, BETWEEN)
            ValueKind.DAYS -> listOf(WITHIN, NOT_WITHIN)
            ValueKind.BOOL -> listOf(IS_TRUE, IS_FALSE)
            ValueKind.SOURCE, ValueKind.FORMAT -> listOf(IS, IS_NOT)
        }
    }
}

enum class MatchMode { ALL, ANY }

enum class SmartOrder(val label: String) {
    MOST_PLAYED("Most played"),
    LEAST_PLAYED("Least played"),
    RECENTLY_ADDED("Recently added"),
    RECENTLY_PLAYED("Recently played"),
    RANDOM("Random"),
    TITLE("Title"),
}

/** Audio formats a Format rule can name, each with the MIME types that mean it. */
enum class AudioFormat(val label: String, val mimes: List<String>) {
    FLAC("FLAC", listOf("audio/flac", "audio/x-flac")),
    MP3("MP3", listOf("audio/mpeg", "audio/mp3", "audio/mpeg3", "audio/x-mpeg", "audio/x-mp3")),
    AAC("AAC and M4A", listOf("audio/mp4", "audio/aac", "audio/x-m4a", "audio/m4a", "audio/mp4a-latm", "audio/aacp", "audio/x-aac")),
    OGG("Ogg Vorbis", listOf("audio/ogg", "audio/vorbis", "application/ogg", "audio/x-ogg")),
    OPUS("Opus", listOf("audio/opus")),
    WAV("WAV", listOf("audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave")),
    AIFF("AIFF", listOf("audio/aiff", "audio/x-aiff")),
    WMA("WMA", listOf("audio/x-ms-wma")),
    APE("Monkey's Audio", listOf("audio/ape", "audio/x-ape")),
    DSD("DSD", listOf("audio/dsf", "audio/x-dsf", "audio/x-dff")),
    ;

    companion object {
        fun of(mime: String): AudioFormat? = entries.firstOrNull { mime.lowercase() in it.mimes }
        fun byName(name: String): AudioFormat? = entries.firstOrNull { it.name == name }
    }
}

/**
 * Source rule values: a [SourceKind] name, [DOWNLOADED], or `NAS:<locationId>` for one share.
 */
object SourceValue {
    const val DOWNLOADED = "DOWNLOADED"
    private const val NAS_PREFIX = "NAS:"

    fun share(locationId: String) = NAS_PREFIX + locationId

    /** The location id when [value] names one share. */
    fun shareId(value: String): String? = value.takeIf { it.startsWith(NAS_PREFIX) }?.removePrefix(NAS_PREFIX)?.takeIf { it.isNotEmpty() }

    fun kind(value: String): SourceKind? = runCatching { SourceKind.valueOf(value) }.getOrNull()

    fun isValid(value: String): Boolean = value == DOWNLOADED || kind(value) != null || shareId(value) != null

    /** "Phone", "SD card", "Home NAS"… [shareName] names a share by its location id. */
    fun label(value: String, shareName: (String) -> String? = { null }): String = when {
        value == DOWNLOADED -> "Downloaded"
        shareId(value) != null -> shareName(shareId(value)!!) ?: "A network share"
        else -> when (kind(value)) {
            SourceKind.PHONE -> "Phone"
            SourceKind.SD -> "SD card"
            SourceKind.USB -> "USB drive"
            SourceKind.NAS -> "Any network share"
            null -> value
        }
    }
}

@Serializable
data class SmartRule(
    val field: RuleField,
    val op: RuleOp,
    /** Text, a whole number (seconds for Length, days for dates), a SourceValue or an AudioFormat name. */
    val value: String = "",
    /** The upper bound of [RuleOp.BETWEEN]. */
    val value2: String = "",
) {
    /** A rule still waiting for its value is left out of the matching. */
    val isComplete: Boolean
        get() {
            if (op !in RuleOp.forKind(this.field.kind)) return false
            return when (this.field.kind) {
                ValueKind.TEXT -> value.isNotBlank()
                ValueKind.NUMBER -> value.trim().toLongOrNull() != null && (op != RuleOp.BETWEEN || value2.trim().toLongOrNull() != null)
                ValueKind.DAYS -> (value.trim().toLongOrNull() ?: 0) > 0
                ValueKind.BOOL -> true
                ValueKind.SOURCE -> SourceValue.isValid(value)
                ValueKind.FORMAT -> AudioFormat.byName(value) != null
            }
        }
}

@Serializable
data class SmartRules(
    val match: MatchMode = MatchMode.ALL,
    val rules: List<SmartRule> = emptyList(),
    /** Keep at most this many songs; 0 = all of them. */
    val limit: Int = 0,
    val order: SmartOrder = SmartOrder.MOST_PLAYED,
    /** Leave out songs shorter than this many seconds; 0 = keep every length. */
    val minSeconds: Int = 0,
) {
    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** Rules from storage; null when [json] is missing or unreadable. */
        fun fromJson(json: String?): SmartRules? =
            if (json.isNullOrBlank()) null else runCatching { JSON.decodeFromString(serializer(), json) }.getOrNull()
    }
}

/** Words for rules, as the Playlists list and the playlist footer show them. */
object RuleWords {
    fun value(rule: SmartRule, shareName: (String) -> String? = { null }): String = when (rule.field.kind) {
        ValueKind.TEXT -> rule.value.trim()
        ValueKind.NUMBER -> {
            fun one(v: String) = if (rule.field == RuleField.DURATION) seconds(v.trim().toLongOrNull() ?: 0) else v.trim()
            if (rule.op == RuleOp.BETWEEN) "${one(rule.value)} and ${one(rule.value2)}" else one(rule.value)
        }
        ValueKind.DAYS -> days(rule.value.trim().toLongOrNull() ?: 0)
        ValueKind.BOOL -> ""
        ValueKind.SOURCE -> SourceValue.label(rule.value, shareName)
        ValueKind.FORMAT -> AudioFormat.byName(rule.value)?.label ?: rule.value
    }

    fun days(n: Long): String = if (n == 1L) "1 day" else "$n days"

    /** "3:05" for a length in seconds. */
    fun seconds(s: Long): String = String.format(java.util.Locale.UK, "%d:%02d", s / 60, s % 60)

    /** One rule in a sentence: "played 10 times or more", "genre is Jazz". */
    fun rule(rule: SmartRule, shareName: (String) -> String? = { null }): String {
        val v = value(rule, shareName)
        return when {
            rule.field == RuleField.PLAY_COUNT && rule.op == RuleOp.AT_LEAST -> "played ${rule.value.trim()} times or more"
            rule.field == RuleField.ADDED && rule.op == RuleOp.WITHIN -> "added in the last $v"
            rule.field == RuleField.LAST_PLAYED && rule.op == RuleOp.WITHIN -> "played in the last $v"
            rule.field == RuleField.LAST_PLAYED && rule.op == RuleOp.NOT_WITHIN -> "not played in the last $v"
            rule.field == RuleField.FAVOURITE && rule.op == RuleOp.IS_TRUE -> "hearted songs"
            rule.field == RuleField.FAVOURITE && rule.op == RuleOp.IS_FALSE -> "songs without a heart"
            rule.field.kind == ValueKind.BOOL -> "${rule.field.label.lowercase()} ${rule.op.label}"
            else -> "${fieldWord(rule.field)} ${rule.op.label} $v"
        }
    }

    /** Field names inside a sentence: lower case, except none are proper nouns. */
    private fun fieldWord(f: RuleField) = f.label.lowercase()

    /** "Played 10 times or more", "Genre is Jazz and year at least 1990", "Every song". */
    fun summary(rules: SmartRules, shareName: (String) -> String? = { null }): String {
        val parts = rules.rules.filter { it.isComplete }.map { rule(it, shareName) }
        if (parts.isEmpty()) return "Every song"
        val joined = parts.joinToString(if (rules.match == MatchMode.ALL) " and " else " or ")
        return joined.replaceFirstChar { it.uppercase() }
    }

    /** "play count at least 10 · sorted by most played · up to 50 songs". */
    fun details(rules: SmartRules, shareName: (String) -> String? = { null }): String = buildList {
        val parts = rules.rules.filter { it.isComplete }.map { r ->
            if (r.field.kind == ValueKind.BOOL) "${fieldWord(r.field)} ${r.op.label}" else "${fieldWord(r.field)} ${r.op.label} ${value(r, shareName)}"
        }
        add(if (parts.isEmpty()) "every song" else parts.joinToString(if (rules.match == MatchMode.ALL) " and " else " or "))
        add("sorted by ${rules.order.label.lowercase()}")
        if (rules.limit > 0) add("up to ${rules.limit} songs")
        if (rules.minSeconds > 0) add("none shorter than ${minLength(rules.minSeconds)}")
    }.joinToString(" · ")

    /** "30 s", "1 min", "2 min 30 s". */
    fun minLength(seconds: Int): String = when {
        seconds < 60 -> "$seconds s"
        seconds % 60 == 0 -> "${seconds / 60} min"
        else -> "${seconds / 60} min ${seconds % 60} s"
    }
}

/** The four smart playlists every library starts with (editable, and they may be deleted). */
object SmartSeeds {
    data class Seed(val name: String, val rules: SmartRules)

    val all = listOf(
        Seed("Most played", SmartRules(rules = listOf(SmartRule(RuleField.PLAY_COUNT, RuleOp.AT_LEAST, "10")), limit = 50, order = SmartOrder.MOST_PLAYED)),
        Seed("Recently added", SmartRules(rules = listOf(SmartRule(RuleField.ADDED, RuleOp.WITHIN, "30")), order = SmartOrder.RECENTLY_ADDED)),
        Seed("Never played", SmartRules(rules = listOf(SmartRule(RuleField.PLAY_COUNT, RuleOp.EQ, "0")), order = SmartOrder.RANDOM)),
        Seed("Favourites", SmartRules(rules = listOf(SmartRule(RuleField.FAVOURITE, RuleOp.IS_TRUE)), order = SmartOrder.RECENTLY_ADDED)),
    )
}
