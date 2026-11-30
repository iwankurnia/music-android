package com.iwankurnia.music.feature.sources.shares

import com.iwankurnia.music.core.data.AppSettings
import com.iwankurnia.music.core.model.SourceKind

/**
 * Which shares are in the library, the way Welcome stores it: `nasLocations` holds the share ids
 * left on, and an empty set means "all shares on"; a share switched off as a whole is stored in
 * `excludedFolders` as "NAS:<id>:" (the same form as any source switched off). Pure.
 */
object NasInclusion {
    fun marker(id: String): String = "${SourceKind.NAS.name}:$id:"

    fun isOn(locations: Set<String>, excluded: Set<String>, id: String): Boolean =
        marker(id) !in excluded && (locations.isEmpty() || id in locations)

    fun isOn(s: AppSettings, id: String): Boolean = isOn(s.nasLocations, s.excludedFolders, id)

    /**
     * Switches one share. Off adds its marker (the id may stay in `nasLocations`: the marker wins,
     * and an emptied set would mean "all on"); on removes the marker and lists the id when the set
     * names shares one by one.
     */
    fun set(s: AppSettings, id: String, on: Boolean): AppSettings = if (on) {
        s.copy(
            excludedFolders = s.excludedFolders - marker(id),
            nasLocations = if (s.nasLocations.isEmpty()) s.nasLocations else s.nasLocations + id,
        )
    } else {
        s.copy(excludedFolders = s.excludedFolders + marker(id))
    }

    /** Shares seen for the first time are on by default: listed when the set names shares one by one. */
    fun includeNew(s: AppSettings, ids: Collection<String>): AppSettings =
        if (s.nasLocations.isEmpty() || ids.isEmpty()) s else s.copy(nasLocations = s.nasLocations + ids)
}
