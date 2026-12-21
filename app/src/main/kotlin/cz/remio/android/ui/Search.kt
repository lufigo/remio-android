package cz.remio.android.ui

import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.remio.android.CalendarViewModel
import cz.remio.android.MainViewModel
import cz.remio.android.R
import cz.remio.android.auth.Auth
import cz.remio.core.calendar.newEventFields
import cz.remio.core.calendar.toPatch
import cz.remio.core.model.EventHit
import cz.remio.core.model.SEARCH_NOTES
import cz.remio.core.model.SearchGroup
import cz.remio.core.model.Task
import cz.remio.core.model.recentWith
import cz.remio.core.model.searchEventTimes
import cz.remio.core.model.searchEvents
import cz.remio.core.model.searchGroups
import cz.remio.core.model.searchMarks
import cz.remio.core.model.searchTasks
import cz.remio.core.notes.NoteHit
import cz.remio.core.notes.NotesApi
import cz.remio.core.notes.NotesStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Ctrl+K anywhere in the app: the activity sees the key, the navigation opens or closes the search. */
object SearchShortcut { val presses = MutableSharedFlow<Unit>(extraBufferCapacity = 1) }

/**
 * Where the search was opened from, the second choice of its scope: "list:<id>", "notes:<collection id>", "calendar:" or
 * "" for nowhere in particular.
 */
private class Place(place: String) {
    val kind = place.substringBefore(":")
    val id = place.substringAfter(":", "")
}

private sealed interface Hit {
    val key: String
    data class Recent(val text: String) : Hit { override val key get() = "r$text" }
    data class TaskHit(val task: Task, val archived: Boolean) : Hit { override val key get() = "t${task.id}" }
    data class Note(val note: NoteHit, val path: String) : Hit { override val key get() = "n${note.id}" }
    data class Event(val event: EventHit) : Hit { override val key get() = "e${event.id}" }
    data class Action(override val key: String, val icon: Int, val label: String) : Hit
}

/** What a result opens; the caller closes the search first. */
class SearchTargets(val task: (listId: String, id: String) -> Unit, val event: (date: String, id: String) -> Unit, val note: (String) -> Unit)

/**
 * Global search (D-111), the same in every module and the web: tasks and events on the device as you type, notes from the
 * server. Recent searches while the field is empty; with nothing found the query becomes a task, an event or a note.
 */
@Composable
fun GlobalSearch(vm: MainViewModel, place: String, startHere: Boolean, targets: SearchTargets, onClose: () -> Unit, cvm: CalendarViewModel = hiltViewModel()) {
    val auth = vm.auth.collectAsStateWithLifecycle().value as? Auth.LoggedIn ?: return
    val d = vm.data.collectAsStateWithLifecycle().value ?: return
    val cal = cvm.data.collectAsStateWithLifecycle().value
    val archive by vm.archive.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val here = Place(place)
    val notes = remember(auth.conn) { NotesStore(NotesApi(auth.conn), vm.notesCache) }
    val tree by notes.tree.collectAsStateWithLifecycle()
    val prefs = remember { ctx.getSharedPreferences("search", android.content.Context.MODE_PRIVATE) }

    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val query = field.text
    val q = query.trim()
    var onlyHere by rememberSaveable { mutableStateOf(startHere && place.isNotEmpty()) }
    var at by rememberSaveable { mutableStateOf(0) }
    var arrows by remember { mutableStateOf(false) }
    var withArchive by rememberSaveable { mutableStateOf(false) }
    var recent by remember { mutableStateOf(readRecent(prefs, auth.userId)) }
    fun saveRecent(next: List<String>) { recent = next; writeRecent(prefs, auth.userId, next) }
    // the note hits of the last finished search stay up until the new ones land
    var noteHits by remember { mutableStateOf(emptyList<NoteHit>()) }
    var answered by remember { mutableStateOf<String?>(null) }
    var defaultCalendar by remember { mutableStateOf(prefs.getString("calendar.${auth.userId}", null)) }
    var creating by remember { mutableStateOf(false) }

    LaunchedEffect(notes) { notes.refresh() }
    LaunchedEffect(auth.conn) {
        runCatching { auth.api.meDefaults() }.onSuccess { defaultCalendar = it.prefs?.defaultCalendarId; prefs.edit().putString("calendar.${auth.userId}", defaultCalendar).apply() }
    }
    LaunchedEffect(q, notes) {
        if (q.isEmpty()) { noteHits = emptyList(); answered = ""; return@LaunchedEffect }
        delay(200)
        noteHits = runCatching { notes.api.search(q) }.getOrDefault(emptyList()).take(SEARCH_NOTES)
        answered = q
    }
    val pending = q.isNotEmpty() && answered != q

    val inHere = onlyHere && place.isNotEmpty()
    fun applies(group: SearchGroup) = !inHere || when (here.kind) { "list" -> group == SearchGroup.TASKS; "notes" -> group == SearchGroup.NOTES; else -> group == SearchGroup.EVENTS }
    val archived = if (withArchive) archive.tasks else emptyList()
    val archivedIds = archived.map { it.id }.toSet()
    val events = if (cal == null || !applies(SearchGroup.EVENTS)) emptyList() else
        searchEvents(cal.events, q, d.today) { r -> cal.calMap[r.listId] ?: cal.invitedAll[r.id]?.cal }.map(Hit::Event)
    val tasks = if (!applies(SearchGroup.TASKS)) emptyList() else
        searchTasks(d.tasks + archived, q, here.id.takeIf { inHere }).map { Hit.TaskHit(it, it.id in archivedIds) }
    val noteRows = if (q.isEmpty() || !applies(SearchGroup.NOTES)) emptyList() else
        noteHits.filter { !inHere || it.collectionId == here.id }.map { h -> Hit.Note(h, notePath(tree, h, stringResource(R.string.notes_untitled))) }
    val hits: List<Hit> = searchGroups(inCalendar = here.kind == "calendar").flatMap { when (it) { SearchGroup.EVENTS -> events; SearchGroup.NOTES -> noteRows; SearchGroup.TASKS -> tasks } }

    // no dead ends: with nothing found the query can become a task, an event or a note
    val list = d.lists.find { here.kind == "list" && it.id == here.id } ?: d.lists.firstOrNull()
    val calendar = cal?.calendars?.find { it.id == defaultCalendar && !it.hidden && it.canEdit } ?: cal?.defaultCalendar?.takeIf { it.canEdit }
    val collections = tree?.collections.orEmpty().filter { it.canEdit }
    val collection = collections.find { here.kind == "notes" && it.id == here.id } ?: collections.firstOrNull()
    val actions = buildList {
        if (inHere) add(Hit.Action("all", ic.search, stringResource(R.string.search_everywhere)))
        if (list != null) add(Hit.Action("task", ic.circleCheck, stringResource(R.string.search_new_task, q)))
        if (calendar != null) add(Hit.Action("event", ic.cal, stringResource(R.string.search_new_event, q)))
        if (collection != null) add(Hit.Action("note", ic.file, stringResource(R.string.search_new_note, q)))
    }
    val rows: List<Hit> = if (q.isEmpty()) recent.map(Hit::Recent) else if (hits.isNotEmpty() || pending) hits else actions
    val empty = q.isNotEmpty() && !pending && hits.isEmpty()
    val selected = at.coerceIn(0, maxOf(0, rows.size - 1))
    // a selection is shown only where it can be moved: with a hardware keyboard
    val config = LocalConfiguration.current
    val hardKeys = config.keyboard == Configuration.KEYBOARD_QWERTY && config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES
    val showSelection = hardKeys || arrows

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun type(value: TextFieldValue) { val next = value.copy(value.text.take(200)); if (next.text != field.text) at = 0; field = next }
    fun fill(text: String) { type(TextFieldValue(text, TextRange(text.length))); focus.requestFocus() }
    fun chooseScope(narrow: Boolean) { onlyHere = narrow; at = 0; focus.requestFocus() }
    fun dismiss() { if (query.isNotEmpty()) fill("") else { keyboard?.hide(); onClose() } }
    fun done(go: () -> Unit) { saveRecent(recentWith(recent, q)); keyboard?.hide(); onClose(); go() }

    fun create(key: String) {
        if (creating) return
        val title = q
        when (key) {
            "task" -> {
                val l = list ?: return
                val id = vm.addTask(l.id, title) ?: return
                creating = true
                // the detail closes itself on a task it does not know yet
                scope.launch { withTimeoutOrNull(3_000) { vm.data.first { it?.tasks?.any { t -> t.id == id } == true } }; done { targets.task(l.id, id) } }
            }
            "event" -> {
                val c = calendar ?: return
                val (start, end) = searchEventTimes(d.today, LocalTime.now().hour)
                val id = cvm.createEvent(c.id, newEventFields(title, start, end, false).toPatch())
                done { targets.event(d.today, id) }
            }
            "note" -> {
                val c = collection ?: return
                creating = true
                scope.launch {
                    val id = notes.create(c.id, null, "note", title.take(500))
                    creating = false
                    if (id != null) done { targets.note(id) } else Toast.makeText(ctx, R.string.notes_err_network, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    fun open(hit: Hit?) {
        when (hit) {
            null -> {}
            is Hit.Recent -> fill(hit.text)
            is Hit.TaskHit -> if (!hit.archived) done { targets.task(hit.task.listId, hit.task.id) }
            is Hit.Note -> done { targets.note(hit.note.id) }
            is Hit.Event -> done { targets.event(hit.event.start.take(10), hit.event.id) }
            is Hit.Action -> if (hit.key == "all") chooseScope(false) else create(hit.key)
        }
    }
    fun forget(text: String) { saveRecent(recent - text); at = 0; focus.requestFocus() }

    // results keep their headings as separate items, so the selected row can be scrolled to
    val entries: List<Any> = buildList {
        var last: Class<*>? = null
        for (r in rows) {
            val heading = when (r) { is Hit.Recent -> R.string.search_recent; is Hit.Event -> R.string.search_events_group; is Hit.Note -> R.string.search_notes_group; is Hit.TaskHit -> R.string.search_tasks_group; is Hit.Action -> null }
            if (heading != null && r.javaClass != last) add(heading)
            last = r.javaClass
            add(r)
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(selected, rows.size) {
        val index = entries.indexOfFirst { it is Hit && it.key == rows.getOrNull(selected)?.key }
        val visible = listState.layoutInfo.visibleItemsInfo
        if (index < 0 || visible.isEmpty() || !showSelection) return@LaunchedEffect
        val first = visible.first().index
        val lastFull = visible.last().index - 1
        if (index <= first) listState.scrollToItem(maxOf(0, index - 1))
        else if (index > lastFull) listState.scrollToItem(first + (index - lastFull))
    }

    BackHandler { dismiss() }
    val scheme = MaterialTheme.colorScheme
    val onSv = scheme.onSurfaceVariant
    Surface(
        Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            val handled = when (ev.key) {
                Key.Escape, Key.DirectionDown, Key.DirectionUp, Key.Enter, Key.NumPadEnter -> true
                Key.Tab -> place.isNotEmpty()
                Key.Delete, Key.Backspace -> query.isEmpty() && rows.getOrNull(selected) is Hit.Recent && showSelection
                else -> false
            }
            if (handled && ev.type == KeyEventType.KeyDown) when (ev.key) {
                Key.Escape -> dismiss()
                Key.DirectionDown -> { arrows = true; if (rows.isNotEmpty()) at = (selected + 1) % rows.size }
                Key.DirectionUp -> { arrows = true; if (rows.isNotEmpty()) at = (selected - 1 + rows.size) % rows.size }
                Key.Tab -> chooseScope(!onlyHere)
                Key.Delete, Key.Backspace -> (rows.getOrNull(selected) as? Hit.Recent)?.let { forget(it.text) }
                else -> open(rows.getOrNull(selected))
            }
            handled
        },
        color = scheme.background,
    ) {
        Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize().statusBarsPadding()) {
                // .search with a back arrow, the typed text and a clear button
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).fillMaxWidth().height(56.dp).clip(RoundedCornerShape(28.dp)).background(scheme.surfaceContainer).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton({ keyboard?.hide(); onClose() }) { Ic(ic.back, tint = onSv, description = stringResource(R.string.back)) }
                    val hint = stringResource(R.string.search_hint)
                    BasicTextField(
                        field, ::type, Modifier.weight(1f).padding(start = 4.dp).focusRequester(focus), singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                        decorationBox = { inner -> Box { if (query.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = onSv, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() } },
                    )
                    if (query.isNotEmpty()) IconButton({ fill("") }) { Ic(ic.x, tint = onSv, description = stringResource(R.string.search_clear)) }
                }
                // the scopes keep a gap before the results
                Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!inHere, { chooseScope(false) }, colors = chipColors(), label = { Text(stringResource(R.string.search_scope_all)) }, leadingIcon = if (!inHere) ({ Ic(ic.check, size = 18.dp) }) else null)
                    if (place.isNotEmpty()) FilterChip(
                        inHere, { chooseScope(true) }, colors = chipColors(), leadingIcon = if (inHere) ({ Ic(ic.check, size = 18.dp) }) else null,
                        label = { Text(stringResource(when (here.kind) { "list" -> R.string.search_scope_list; "notes" -> R.string.search_scope_collection; else -> R.string.search_scope_calendar })) },
                    )
                }
                if (empty) Text(stringResource(R.string.search_nothing), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = onSv)
                LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                    itemsIndexed(entries, key = { _, e -> if (e is Hit) e.key else "h$e" }) { _, e ->
                        if (e !is Hit) { GroupHeader(stringResource(e as Int)); return@itemsIndexed }
                        val on = showSelection && e.key == rows.getOrNull(selected)?.key
                        val row = Modifier.fillMaxWidth().background(if (on) scheme.secondaryContainer else scheme.background).semantics { this.selected = on }
                        when (e) {
                            is Hit.Recent -> ResultRow(ic.clock, AnnotatedString(e.text), row.clickable { open(e) }) {
                                IconButton({ forget(e.text) }) { Ic(ic.x, tint = onSv, size = 18.dp, description = stringResource(R.string.search_forget, e.text)) }
                            }
                            is Hit.TaskHit -> TaskRow(
                                e.task, emptyList(), d.lists.find { it.id == e.task.listId }?.name, parseColor(d.lists.find { it.id == e.task.listId }?.color, scheme.primary), d.today,
                                onToggle = { vm.toggleDone(e.task) }, readOnly = e.archived, highlight = q,
                                modifier = row.clickable(enabled = !e.archived) { open(e) },
                            )
                            is Hit.Note -> ResultRow(
                                ic.file, marked(e.note.title.ifEmpty { stringResource(R.string.notes_untitled) }, q), row.clickable { open(e) },
                                text = e.note.snippet.takeIf { it.isNotBlank() }?.let { marked(it, q) }, path = e.path,
                            )
                            is Hit.Event -> ResultRow(
                                ic.cal, marked(e.event.title.ifEmpty { stringResource(R.string.cal_untitled) }, q), row.clickable { open(e) },
                                text = e.event.location.takeIf { it.isNotBlank() }?.let { marked(it, q) },
                                path = listOfNotNull(e.event.calendar.name, whenText(e.event.start), if (e.event.recurring) stringResource(R.string.repeats) else null).joinToString(" · "),
                                tint = calColor(e.event.color),
                            )
                            is Hit.Action -> ResultRow(e.icon, AnnotatedString(e.label), row.clickable(enabled = !creating) { open(e) })
                        }
                    }
                    if (q.isNotEmpty() && applies(SearchGroup.TASKS) && archive.more) item("archive") {
                        Column(Modifier.padding(16.dp)) {
                            FilledTonalButton({ withArchive = true; vm.loadArchive(); focus.requestFocus() }, Modifier.fillMaxWidth(), enabled = !archive.busy) { Text(stringResource(R.string.search_archive), style = MaterialTheme.typography.labelLarge) }
                            Text(stringResource(R.string.archive_note_short), Modifier.padding(8.dp).fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = onSv, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

/** A result: icon, title, a text line and where it is. */
@Composable
private fun ResultRow(
    icon: Int, title: AnnotatedString, modifier: Modifier, text: AnnotatedString? = null, path: String = "",
    tint: androidx.compose.ui.graphics.Color? = null, trailing: (@Composable () -> Unit)? = null,
) {
    val onSv = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = if (trailing != null) 4.dp else 16.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Ic(icon, tint = tint ?: onSv)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = onSv, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (path.isNotEmpty()) Text(path, style = MaterialTheme.typography.bodySmall, color = onSv, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

/** [text] with the parts that match the query marked. */
@Composable
private fun marked(text: String, query: String): AnnotatedString =
    highlighted(text, query, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)

/** Collection and the folders above a note. */
private fun notePath(tree: cz.remio.core.notes.NoteTree?, h: NoteHit, untitled: String): String {
    tree ?: return ""
    val chain = ArrayDeque<String>()
    var parent = tree.node(h.id)?.parentId
    var guard = 0
    while (parent != null && guard++ < 50) { val n = tree.node(parent) ?: break; chain.addFirst(n.title.ifEmpty { untitled }); parent = n.parentId }
    return (listOfNotNull(tree.collection(h.collectionId)?.name) + chain).joinToString(" › ")
}

private fun whenText(start: String): String = runCatching {
    val day = LocalDate.parse(start.take(10)).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    if (start.length > 10) "$day ${start.substring(11, 16)}" else day
}.getOrDefault(start)

// recent searches stay on this device, per account
private fun readRecent(p: android.content.SharedPreferences, user: String): List<String> = runCatching {
    val a = org.json.JSONArray(p.getString("recent.$user", "[]"))
    List(a.length()) { a.getString(it) }
}.getOrDefault(emptyList())
private fun writeRecent(p: android.content.SharedPreferences, user: String, list: List<String>) =
    p.edit().putString("recent.$user", org.json.JSONArray(list).toString()).apply()
