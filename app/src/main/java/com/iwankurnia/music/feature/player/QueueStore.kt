package com.iwankurnia.music.feature.player

import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Station
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class SavedItem(val id: String, val flag: Int = 0, val ord: Double = 0.0, val station: Station? = null)

/** The queue as it was, so the mini player shows the last song after the app is restarted. */
@Serializable
data class SavedQueue(
    val items: List<SavedItem> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = 0,
    val label: String = "",
)

/** A small JSON file in filesDir, written atomically. */
class QueueStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun load(): SavedQueue? = runCatching { if (file.exists()) json.decodeFromString(SavedQueue.serializer(), file.readText()) else null }.getOrNull()

    fun save(q: SavedQueue) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(SavedQueue.serializer(), q))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }

    companion object {
        /**
         * The saved items that still exist: songs from the library (hidden or deleted ones dropped),
         * stations as saved. Index points at the saved current item, or the nearest one left.
         */
        fun resolve(q: SavedQueue): Triple<List<Pair<SavedItem, Any>>, Int, Long> {
            val ids = q.items.mapNotNull { PlayerItems.songId(it.id) }
            val songs = Library.songsByIds(ids).associateBy { it.id }
            val kept = mutableListOf<Pair<SavedItem, Any>>()
            var index = 0
            var position = q.positionMs
            q.items.forEachIndexed { i, s ->
                val v: Any? = PlayerItems.songId(s.id)?.let { songs[it] } ?: s.station
                if (i == q.index) { index = kept.size; if (v == null) position = 0 }
                if (v != null) kept += s to v
            }
            return Triple(kept, index.coerceAtMost((kept.size - 1).coerceAtLeast(0)), position)
        }
    }
}
