package com.iwankurnia.music.feature.collections.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.ui.ChoicePill
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.Segmented
import com.iwankurnia.music.core.ui.formatCount
import com.iwankurnia.music.core.ui.groupShape
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.collections.data.PlaylistStore
import com.iwankurnia.music.feature.collections.smart.AudioFormat
import com.iwankurnia.music.feature.collections.smart.MatchMode
import com.iwankurnia.music.feature.collections.smart.RuleField
import com.iwankurnia.music.feature.collections.smart.RuleOp
import com.iwankurnia.music.feature.collections.smart.RuleWords
import com.iwankurnia.music.feature.collections.smart.SmartOrder
import com.iwankurnia.music.feature.collections.smart.SmartPlaylists
import com.iwankurnia.music.feature.collections.smart.SmartRule
import com.iwankurnia.music.feature.collections.smart.SmartRules
import com.iwankurnia.music.feature.collections.smart.SourceValue
import com.iwankurnia.music.feature.collections.smart.ValueKind
import com.iwankurnia.music.nav.PlaylistRoute
import com.iwankurnia.music.nav.SmartPlaylistEditRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val NEW_RULE = SmartRule(RuleField.ARTIST, RuleOp.CONTAINS)

/** Choices the editor offers that come from the library itself. */
private data class LibraryChoices(val sources: List<String>, val formats: List<AudioFormat>)

private fun libraryChoices(): LibraryChoices {
    val kinds = Library.db.rawQuery("SELECT DISTINCT source, source_id FROM songs WHERE hidden = 0", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
    }
    val sources = buildList {
        add(SourceKind.PHONE.name)
        if (kinds.any { it.first == SourceKind.SD.name }) add(SourceKind.SD.name)
        if (kinds.any { it.first == SourceKind.USB.name }) add(SourceKind.USB.name)
        val shares = kinds.filter { it.first == SourceKind.NAS.name }.map { it.second }.distinct()
        if (shares.isNotEmpty()) add(SourceKind.NAS.name)
        shares.forEach { add(SourceValue.share(it)) }
        if (shares.isNotEmpty()) add(SourceValue.DOWNLOADED)
    }
    val mimes = Library.db.rawQuery("SELECT DISTINCT LOWER(mime) FROM songs WHERE hidden = 0", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0)) }
    }
    val formats = AudioFormat.entries.filter { f -> mimes.any { it in f.mimes } }.ifEmpty { AudioFormat.entries }
    return LibraryChoices(sources, formats)
}

private fun suggestions(field: RuleField): List<String> {
    val col = when (field) {
        RuleField.ARTIST -> "artist"
        RuleField.ALBUM -> "album"
        RuleField.ALBUM_ARTIST -> "album_artist"
        RuleField.GENRE -> "genre"
        else -> return emptyList()
    }
    return Library.db.rawQuery("SELECT DISTINCT $col FROM songs WHERE hidden = 0 AND $col != '' ORDER BY $col COLLATE NOCASE LIMIT 2000", null)
        .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
}

/** Smart playlist rules (SmartPlaylist.dc.html): name, all/any, rules, limit and order, a live count. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartEditScreen(nav: NavController, id: Long) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val cancel = dropUnlessResumed { nav.popBackStack() }
    var loaded by rememberSaveable { mutableStateOf(id == 0L) }
    var name by rememberSaveable { mutableStateOf("") }
    var json by rememberSaveable { mutableStateOf(SmartRules(rules = listOf(NEW_RULE), limit = 0).toJson()) }
    val rules = remember(json) { SmartRules.fromJson(json) ?: SmartRules() }
    fun update(change: (SmartRules) -> SmartRules) { json = change(rules).toJson() }
    var count by remember { mutableStateOf<Int?>(null) }
    var choices by remember { mutableStateOf(LibraryChoices(listOf(SourceKind.PHONE.name), AudioFormat.entries)) }
    var editingValue by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (!loaded) {
            withContext(Dispatchers.IO) { PlaylistStore.row(id) }?.let { p ->
                name = p.name
                SmartRules.fromJson(p.rulesJson)?.let { json = it.toJson() }
            }
            loaded = true
        }
        choices = withContext(Dispatchers.IO) { libraryChoices() }
    }
    LaunchedEffect(json, loaded) {
        if (!loaded) return@LaunchedEffect
        delay(250)
        count = withContext(Dispatchers.IO) { runCatching { SmartPlaylists.count(rules) }.getOrNull() }
    }

    fun save() {
        if (saving) return
        saving = true
        scope.launch {
            val newId = withContext(Dispatchers.IO) { PlaylistStore.saveSmart(id, name.ifBlank { "Smart playlist" }, rules) }
            if (id == 0L) {
                nav.navigate(PlaylistRoute(newId)) { popUpTo<SmartPlaylistEditRoute> { inclusive = true } }
            } else {
                nav.popBackStack()
            }
        }
    }

    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxSize()
            .background(cs.surface)
            .verticalScroll(scroll)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 60.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.fillMaxWidth().parallaxTitle(scroll), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.fillMaxWidth()) {
                RoundIconButton(Icons.Rounded.Close, "Cancel", cancel, Modifier.align(Alignment.CenterStart))
                PillButton("Save", ::save, Modifier.align(Alignment.CenterEnd), style = PillStyle.ACCENT, enabled = loaded && !saving)
            }
            val c = count
            ScreenTitle(
                "Smart playlist",
                when (c) { null -> "Counting…"; 1 -> "1 song matches right now"; else -> "${formatCount(c)} songs match right now" },
            )
        }
        if (!loaded) return@Column

        LabelledField("Name", name, { name = it }, placeholder = "Smart playlist", shape = RoundedCornerShape(22.dp))

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Segmented(
                listOf("All rules", "Any rule"),
                if (rules.match == MatchMode.ALL) "All rules" else "Any rule",
                { o -> update { it.copy(match = if (o == "All rules") MatchMode.ALL else MatchMode.ANY) } },
                Modifier.width(260.dp),
            )
        }

        SectionCap("Rules")
        if (rules.rules.isEmpty()) {
            Text(
                "No rules: every song in the library matches.", fontSize = 14.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rules.rules.forEachIndexed { i, r ->
                    FlowRow(
                        Modifier
                            .fillMaxWidth()
                            .clip(groupShape(i, rules.rules.size))
                            .background(cs.surfaceContainer)
                            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        fun set(nr: SmartRule) = update { s -> s.copy(rules = s.rules.toMutableList().also { it[i] = nr }) }
                        TokenMenu(r.field.label, RuleField.entries, { it.label }, { f ->
                            if (f != r.field) {
                                val keep = f.kind == r.field.kind
                                set(SmartRule(f, if (keep) r.op else RuleOp.forKind(f.kind).first(), if (keep) r.value else "", if (keep) r.value2 else ""))
                            }
                        }, chevron = true, description = "Change field")
                        TokenMenu(r.op.label, RuleOp.forKind(r.field.kind), { it.label }, { op -> set(r.copy(op = op)) })
                        when (r.field.kind) {
                            ValueKind.BOOL -> Unit
                            ValueKind.SOURCE -> TokenMenu(
                                if (r.value.isBlank()) "Choose" else SourceValue.label(r.value, Hooks.nasName),
                                choices.sources, { SourceValue.label(it, Hooks.nasName) }, { v -> set(r.copy(value = v)) }, value = true,
                            )
                            ValueKind.FORMAT -> TokenMenu(
                                AudioFormat.byName(r.value)?.label ?: "Choose",
                                choices.formats, { it.label }, { f -> set(r.copy(value = f.name)) }, value = true,
                            )
                            else -> TokenPill(
                                if (r.isComplete) RuleWords.value(r) else "Choose",
                                { editingValue = i }, value = true,
                            )
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            RoundIconButton(
                                Icons.Rounded.Remove, "Remove rule ${r.field.label}",
                                { update { s -> s.copy(rules = s.rules.filterIndexed { j, _ -> j != i }) } },
                                container = androidx.compose.ui.graphics.Color.Transparent, content = cs.onSurfaceVariant, size = 40.dp,
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PillButton("Add a rule", { update { it.copy(rules = it.rules + NEW_RULE) }; editingValue = rules.rules.size }, icon = Icons.Rounded.Add)
        }

        SectionCap("Limit and order")
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FlowRow(
                Modifier.fillMaxWidth().clip(groupShape(0, 2)).background(cs.surfaceContainer).padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Keep", fontSize = 15.sp, color = cs.onSurface)
                TokenMenu(
                    if (rules.limit == 0) "All songs" else songsLabel(rules.limit),
                    listOf(0, 10, 25, 50, 100, 250, 500), { if (it == 0) "All songs" else songsLabel(it) },
                    { n -> update { it.copy(limit = n) } }, value = true,
                )
                Text("by", fontSize = 15.sp, color = cs.onSurface)
                TokenMenu(rules.order.label, SmartOrder.entries, { it.label }, { o -> update { it.copy(order = o) } })
            }
            FlowRow(
                Modifier.fillMaxWidth().clip(groupShape(1, 2)).background(cs.surfaceContainer).padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Leave out songs shorter than", fontSize = 15.sp, color = cs.onSurface)
                TokenMenu(
                    if (rules.minSeconds == 0) "No limit" else RuleWords.minLength(rules.minSeconds),
                    listOf(0, 30, 60, 120, 300), { if (it == 0) "No limit" else RuleWords.minLength(it) },
                    { n -> update { it.copy(minSeconds = n) } }, value = true,
                )
            }
        }
        Text(
            "Fields: title, artist, album, album artist, genre, year, added, last played, play count, skips, favourite, " +
                "source (phone, SD, USB, NAS, downloaded), format, bit depth and length.",
            fontSize = 13.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
        )
    }

    editingValue?.let { i ->
        val r = rules.rules.getOrNull(i)
        if (r == null || r.field.kind in setOf(ValueKind.BOOL, ValueKind.SOURCE, ValueKind.FORMAT)) {
            editingValue = null
        } else {
            ValueDialog(r, onDismiss = { editingValue = null }) { nr ->
                editingValue = null
                update { s -> s.copy(rules = s.rules.toMutableList().also { if (i in it.indices) it[i] = nr }) }
            }
        }
    }
}

/** The value of a text, number or date rule; text fields suggest what the library holds. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ValueDialog(rule: SmartRule, onDismiss: () -> Unit, onDone: (SmartRule) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val duration = rule.field == RuleField.DURATION
    fun shown(v: String) = if (duration && v.isNotBlank()) RuleWords.seconds(v.toLongOrNull() ?: 0) else v
    var a by rememberSaveable { mutableStateOf(shown(rule.value)) }
    var b by rememberSaveable { mutableStateOf(shown(rule.value2)) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun parse(v: String): String? = if (duration) parseLength(v)?.toString() else v.trim().toLongOrNull()?.toString()
    val between = rule.op == RuleOp.BETWEEN
    val result: SmartRule? = when (rule.field.kind) {
        ValueKind.TEXT -> if (a.isNotBlank()) rule.copy(value = a.trim()) else null
        ValueKind.DAYS -> a.trim().toLongOrNull()?.takeIf { it > 0 }?.let { rule.copy(value = it.toString()) }
        else -> {
            val pa = parse(a)
            val pb = if (between) parse(b) else ""
            if (pa != null && pb != null) rule.copy(value = pa, value2 = if (between) pb else "") else null
        }
    }
    val title = rule.field.label + " " + rule.op.label
    PillDialog(title.replaceFirstChar { it.uppercase() }, onDismiss, "Done", { result?.let(onDone) }, confirmEnabled = result != null) {
        when (rule.field.kind) {
            ValueKind.TEXT -> {
                val all by produceSuggestions(rule.field)
                LabelledField(rule.field.label, a, { a = it }, focus = focus, onDone = { result?.let(onDone) })
                val matches = remember(a, all) {
                    val t = a.trim()
                    all.filter { t.isEmpty() || it.contains(t, ignoreCase = true) }.filter { !it.equals(t, ignoreCase = true) }.take(6)
                }
                if (matches.isNotEmpty()) {
                    Group {
                        matches.forEach { m ->
                            item {
                                Text(
                                    m, fontSize = 15.sp, color = cs.onSurface, maxLines = 1,
                                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { a = m }.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 13.dp),
                                )
                            }
                        }
                    }
                }
            }
            ValueKind.DAYS -> {
                LabelledField("Days", a, { a = it.filter(Char::isDigit) }, number = true, focus = focus, onDone = { result?.let(onDone) })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 30, 60, 90, 365).forEach { n -> ChoicePill(RuleWords.days(n.toLong()), a == n.toString(), { a = n.toString() }) }
                }
            }
            else -> {
                val label = when {
                    duration -> "Minutes and seconds, like 3:30"
                    rule.field == RuleField.BIT_DEPTH -> "Bits, like 16 or 24"
                    else -> rule.field.label
                }
                LabelledField(if (between) "From" else label, a, { a = it.filter { c -> c.isDigit() || (duration && c == ':') } }, number = !duration, focus = focus)
                if (between) LabelledField("To", b, { b = it.filter { c -> c.isDigit() || (duration && c == ':') } }, number = !duration)
                if (duration && !between) Text("A number on its own counts as minutes.", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}

@Composable
private fun produceSuggestions(field: RuleField) = androidx.compose.runtime.produceState(emptyList<String>(), field) {
    value = withContext(Dispatchers.IO) { runCatching { suggestions(field) }.getOrDefault(emptyList()) }
}

/** "3:30" → 210 s; "3" → 180 s (whole minutes); blank or nonsense → null. */
fun parseLength(text: String): Long? {
    val t = text.trim()
    if (t.isEmpty()) return null
    if (':' in t) {
        val (m, s) = t.split(':', limit = 2)
        val mm = m.ifBlank { "0" }.toLongOrNull() ?: return null
        val ss = s.ifBlank { "0" }.toLongOrNull() ?: return null
        if (ss >= 60) return null
        return mm * 60 + ss
    }
    return t.toLongOrNull()?.times(60)
}
