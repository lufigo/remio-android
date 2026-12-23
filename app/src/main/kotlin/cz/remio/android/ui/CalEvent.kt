package cz.remio.android.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.material3.ExtendedFloatingActionButton
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.remio.android.CalendarViewModel
import cz.remio.android.R
import kotlinx.coroutines.launch
import cz.remio.core.calendar.Occ
import cz.remio.core.calendar.Preset
import cz.remio.core.calendar.RuleEnd
import cz.remio.core.calendar.findOcc
import cz.remio.core.calendar.newEventFields
import cz.remio.core.calendar.presetRule
import cz.remio.core.calendar.ruleEnd
import cz.remio.core.calendar.rulePreset
import cz.remio.core.calendar.toPatch
import cz.remio.core.calendar.withEnd
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Only web links open from an event: its fields may come from someone else's calendar or an imported .ics, so a
 * `javascript:`, `intent:` or `file:` value never reaches an Intent.
 */
fun safeWebUri(s: String?): Uri? {
    val t = s?.trim().orEmpty()
    if (t.isEmpty() || t.length > 2048) return null
    val u = runCatching { Uri.parse(t) }.getOrNull() ?: return null
    // a user name in the link (https://bank.cz@evil.example) hides where it really goes
    return u.takeIf { (it.scheme == "https" || it.scheme == "http") && !it.host.isNullOrBlank() && it.userInfo == null }
}

internal fun openUri(ctx: android.content.Context, u: Uri) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The occurrence a destination points at, or null while the data loads or once it is gone. */
@Composable
private fun rememberOcc(cvm: CalendarViewModel, arg: String): Occ? {
    val d = cvm.data.collectAsStateWithLifecycle().value ?: return null
    val (id, rid) = parseEventArg(arg)
    return remember(d, id, rid) { findOcc(d.events, d.calMap, id, rid, invited = d.invitedAll) }
}

/** Event detail (D-099): everything about one occurrence; Edit and Delete only where the calendar allows writing. */
@Composable
fun EventDetailScreen(arg: String, onBack: () -> Unit, onOpen: (String) -> Unit, notify: (String, () -> Unit) -> Unit, cvm: CalendarViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val d = cvm.data.collectAsStateWithLifecycle().value
    val o = rememberOcc(cvm, arg)
    val deletedMsg = stringResource(R.string.cal_event_deleted)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var wasThere by remember { mutableStateOf(false) }
    if (o != null) wasThere = true
    LaunchedEffect(o == null, d) { if (o == null && d != null && wasThere) onBack() } // deleted elsewhere
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Ic(ic.back, description = stringResource(R.string.back)) }
            Spacer(Modifier.weight(1f))
            if (o != null && d != null && d.canEditOcc(o)) {
                if (!o.ev.busy) Box {
                    var pick by remember { mutableStateOf(false) }
                    val res = androidx.compose.ui.platform.LocalResources.current
                    IconButton({ pick = true }) { Ic(ic.copy, description = stringResource(R.string.cal_copy_to)) }
                    DropdownMenu(pick, { pick = false }) {
                        for (c in d.calendars.filter { it.canEdit }) DropdownMenuItem({ Text(c.name) }, {
                            pick = false
                            val id = cvm.copyOcc(o, c.id)
                            notify(res.getString(R.string.cal_copied, c.name)) { cvm.trashCopy(id, c.id) }
                        }, leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(calColor(c.color))) })
                    }
                }
                IconButton({
                    cvm.deleteOcc(o) { undo -> notify(deletedMsg, undo) }
                    if (!o.recurring) onBack()
                }) { Ic(ic.trash, description = stringResource(R.string.delete)) }
            }
        }
        if (o == null || d == null) {
            if (d != null) Text(stringResource(R.string.cal_event_gone), Modifier.padding(24.dp), color = scheme.onSurfaceVariant)
            return@Column
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 16.dp, bottom = 12.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(end = 12.dp).width(5.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(calColor(o.ev.color ?: o.cal.color)))
                Column {
                    Text(occTitle(o), style = MaterialTheme.typography.headlineSmall)
                    Text(occWhen(ctx, o), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    if (o.ev.status == "tentative") Text(stringResource(R.string.cal_tentative), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    if (o.ev.status == "cancelled") Text(stringResource(R.string.cal_cancelled), style = MaterialTheme.typography.bodyMedium, color = scheme.error)
                }
            }
            if (o.ev.busy) {
                Note(stringResource(R.string.cal_busy_note), Modifier.padding(horizontal = 24.dp))
                return@Column
            }
            val loc = o.ev.location?.takeIf { it.isNotBlank() }
            val conf = safeWebUri(o.ev.conferenceUrl)
            val url = safeWebUri(o.ev.url)
            if (loc != null || conf != null || url != null) Grp {
                if (loc != null) EvRow(R.drawable.ic_map_pin, loc, trailing = {
                    TextButton({ openUri(ctx, Uri.parse("geo:0,0?q=" + Uri.encode(loc))) }) { Text(stringResource(R.string.cal_navigate)) }
                })
                if (loc != null && conf != null) GrpDivider()
                if (conf != null) EvRow(R.drawable.ic_video, conf.host ?: "", sub = conf.toString().substringAfter("://").takeIf { it != conf.host }, trailing = { Button({ openUri(ctx, conf) }) { Text(stringResource(R.string.cal_join)) } })
                if (url != null && (loc != null || conf != null)) GrpDivider()
                if (url != null) EvRow(ic.link, url.toString(), onClick = { openUri(ctx, url) })
            }
            val alarms = d.alarmsOf(o.master.id)
            // alarms are personal (D-092): who cannot edit the event (an invitee, a reader) sets them here
            val ownAlarms = !d.canEditOcc(o)
            var alarmPick by remember { mutableStateOf(false) }
            val invited = o.invite != null && o.master.calendarId !in d.calMap
            Grp {
                var rows = false
                if (!invited) {
                    val kind = when (o.cal.kind) { "subscription" -> R.string.cal_kind_sub; "holidays" -> R.string.cal_kind_holidays; "caldav" -> R.string.cal_kind_caldav; else -> null }
                    EvRow(ic.cal, o.cal.name, trailing = {
                        val tag = kind ?: R.string.cal_shared_tag.takeIf { o.cal.shared }
                        if (tag != null) Text(stringResource(tag), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    })
                    rows = true
                }
                if (alarms.isNotEmpty() || ownAlarms) {
                    if (rows) GrpDivider()
                    rows = true
                alarms.forEachIndexed { i, a ->
                    if (i > 0) GrpDivider()
                    EvRow(ic.bell, alarmLabel(ctx, a.offsetMin, o.allDay), sub = if (a.urgent) stringResource(R.string.cal_urgent_alarm) else null, trailing = {
                        if (ownAlarms) IconButton({ cvm.setAlarm(o.master.id, o.master.calendarId, a.id, null, false, remove = true) }) {
                            Ic(ic.x, description = stringResource(R.string.remove))
                        }
                    })
                }
                if (ownAlarms && alarms.size < 5) {
                    if (alarms.isNotEmpty()) GrpDivider()
                    Box {
                        EvRow(ic.plus, stringResource(R.string.cal_alarm_add), onClick = { alarmPick = true })
                        DropdownMenu(alarmPick, { alarmPick = false }) {
                            for (m in (if (o.allDay) ALL_DAY_ALARMS else TIMED_ALARMS).filter { m -> alarms.none { it.offsetMin == m } }) DropdownMenuItem({ Text(alarmLabel(ctx, m, o.allDay)) }, {
                                alarmPick = false
                                cvm.setAlarm(o.master.id, o.master.calendarId, null, m, false)
                            })
                        }
                    }
                }
                }
                o.ev.travelMin?.takeIf { it > 0 }?.let {
                    if (rows) GrpDivider()
                    rows = true
                    EvRow(R.drawable.ic_car, stringResource(R.string.cal_travel_n, it))
                }
                if (o.recurring) {
                    if (rows) GrpDivider()
                    EvRow(ic.repeat, repeatLabel(ctx, rulePreset(o.master.rrule), o.master.rrule, o.master.start, o.master.startTz))
                }
            }
            var att by remember(o.master.id) { mutableStateOf<cz.remio.core.net.Attendees?>(null) }
            var attReload by remember { mutableStateOf(0) }
            LaunchedEffect(o.master.id, attReload, o.master.calendarId) { if (!o.ev.busy) att = cvm.attendees(o) }
            InvitationSection(o, d, cvm, att?.organizer?.displayName?.ifBlank { null })
            if (o.ev.notes.isNotBlank()) Grp { EvRow(R.drawable.ic_align_left, o.ev.notes) }
            AttendeesSection(o, d, cvm, att) { scope.launch { kotlinx.coroutines.delay(600); attReload++ } }
            CopyToSection(o, d, cvm, onOpen, notify)
            EventTaskLinks(o, d, cvm, onOpen, notify)
            // room for the button over the last rows
            Spacer(Modifier.height(96.dp))
        }
    }
    if (o != null && d != null && d.canEditOcc(o)) ExtendedFloatingActionButton(
        { onOpen("eventedit:$arg") }, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
    ) { Ic(ic.edit); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.edit)) }
    }
}

/** A row of a group: icon, text (and a smaller line), something at the end. */
@Composable
private fun EvRow(icon: Int, text: String, sub: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ic(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(text, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

/** What the form edits, kept as plain values so it survives rotation. */
private data class Form(
    val title: String = "", val allDay: Boolean = false,
    val sd: String, val sm: Int, val ed: String, val em: Int,
    val preset: Preset = Preset.NONE, val rrule: String? = null, val end: RuleEnd = RuleEnd.Never,
    val calendarId: String = "", val alarms: List<Int> = emptyList(), val travel: Int? = null,
    val location: String = "", val url: String = "", val notes: String = "",
) {
    fun start() = if (allDay) sd else "${sd}T${"%02d:%02d".format(sm / 60, sm % 60)}"
    fun end() = if (allDay) LocalDate.parse(ed).plusDays(1).toString() else "${ed}T${"%02d:%02d".format(em / 60, em % 60)}"
    fun valid() = if (allDay) !LocalDate.parse(ed).isBefore(LocalDate.parse(sd)) else LocalDateTime.parse(end()).isAfter(LocalDateTime.parse(start()))
}

/** The form survives rotation and process death as a small JSON object. */
private val FormSaver = androidx.compose.runtime.saveable.Saver<Form?, String>(
    save = { f ->
        f?.let {
            org.json.JSONObject().put("title", it.title).put("allDay", it.allDay).put("sd", it.sd).put("sm", it.sm).put("ed", it.ed).put("em", it.em)
                .put("preset", it.preset.name).put("rrule", it.rrule ?: "")
                .put("end", when (val e = it.end) { is RuleEnd.Until -> "u:" + e.date; is RuleEnd.Count -> "c:" + e.n; else -> "" })
                .put("cal", it.calendarId).put("alarms", org.json.JSONArray(it.alarms)).put("travel", it.travel ?: -1)
                .put("loc", it.location).put("url", it.url).put("notes", it.notes).toString()
        } ?: ""
    },
    restore = { s ->
        s.takeIf { it.isNotEmpty() }?.let { org.json.JSONObject(it) }?.let { j ->
            val e = j.getString("end")
            val al = j.getJSONArray("alarms")
            Form(
                j.getString("title"), j.getBoolean("allDay"), j.getString("sd"), j.getInt("sm"), j.getString("ed"), j.getInt("em"),
                Preset.valueOf(j.getString("preset")), j.getString("rrule").ifEmpty { null },
                when { e.startsWith("u:") -> RuleEnd.Until(e.drop(2)); e.startsWith("c:") -> RuleEnd.Count(e.drop(2).toInt()); else -> RuleEnd.Never },
                j.getString("cal"), List(al.length()) { al.getInt(it) }, j.getInt("travel").takeIf { it >= 0 },
                j.getString("loc"), j.getString("url"), j.getString("notes"),
            )
        }
    },
)

private fun minutesOf(w: String) = if (w.length >= 16) w.substring(11, 13).toInt() * 60 + w.substring(14, 16).toInt() else 0

/**
 * New event and edit (D-099): date and time as tonal chips, the series question on save, a confirmation before
 * throwing away changes. [arg] is "id@rid" when editing; for a new event a date or a date and time, or nothing.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun EventEditScreen(isNew: Boolean, arg: String, onDone: () -> Unit, cvm: CalendarViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val d = cvm.data.collectAsStateWithLifecycle().value ?: return
    val o = if (isNew) null else rememberOcc(cvm, arg)
    if (!isNew && o == null) return
    var base by rememberSaveable(stateSaver = FormSaver) { mutableStateOf<Form?>(null) }
    var f by rememberSaveable(stateSaver = FormSaver) { mutableStateOf<Form?>(null) }
    if (f == null) {
        val init = if (o != null) {
            val ed = if (o.allDay) LocalDate.parse(o.end.take(10)).minusDays(1).toString() else o.end.take(10)
            Form(
                title = o.ev.title, allDay = o.allDay, sd = o.start.take(10), sm = minutesOf(o.start), ed = ed, em = minutesOf(o.end),
                preset = rulePreset(o.master.rrule), rrule = o.master.rrule, end = ruleEnd(o.master.rrule), calendarId = o.cal.id,
                alarms = d.alarmsOf(o.master.id).mapNotNull { it.offsetMin }, travel = o.ev.travelMin,
                location = o.ev.location.orEmpty(), url = o.ev.url.orEmpty(), notes = o.ev.notes,
            )
        } else {
            val now = LocalDateTime.now()
            val date = arg.take(10).takeIf { it.length == 10 } ?: now.toLocalDate().toString()
            val sm = if (arg.length >= 16) minutesOf(arg) else ((now.hour + 1) * 60).coerceAtMost(23 * 60)
            val em = (sm + 60).coerceAtMost(23 * 60 + 59)
            val cal = d.defaultCalendar
            Form(title = cvm.draftTitle, sd = date, sm = sm, ed = date, em = em, calendarId = cal?.id.orEmpty(), alarms = cal?.defaultAlarms?.timed.orEmpty())
        }
        // a name typed in the quick sheet counts as a change, so leaving asks first
        base = if (isNew) init.copy(title = "") else init; f = init
        if (isNew) cvm.draftTitle = ""
    }
    val form = f!!
    val dirty = form != base
    var confirm by remember { mutableStateOf(false) }
    // the alerts of the other kind (timed or all-day), so switching back loses nothing
    var otherAlarms by rememberSaveable { mutableStateOf<ArrayList<Int>?>(null) }
    BackHandler(dirty) { confirm = true }
    val writable = d.calendars.filter { it.canEdit }
    fun set(x: Form) { f = x }
    // offsets of a timed event mean nothing on an all-day one (and back): the calendar's defaults of the new kind
    // replace them, alerts that were removed stay removed
    fun setAllDay(allDay: Boolean) {
        if (allDay == form.allDay) return
        val defaults = d.calMap[form.calendarId]?.defaultAlarms
        val old = if (allDay) defaults?.timed.orEmpty() else defaults?.allDay.orEmpty()
        val new = if (allDay) defaults?.allDay.orEmpty() else defaults?.timed.orEmpty()
        val next: List<Int> = otherAlarms ?: if (form.alarms.isEmpty() && old.isNotEmpty()) emptyList() else new
        otherAlarms = ArrayList(form.alarms)
        set(form.copy(allDay = allDay, alarms = next))
    }

    fun save() {
        val tz = ZoneId.systemDefault().id
        val rrule = when {
            form.preset == Preset.NONE -> null
            form.preset == Preset.CUSTOM -> form.rrule
            else -> presetRule(form.preset, form.start(), form.rrule)
        }?.let { withEnd(it, form.end, form.start(), if (form.allDay) null else tz) }
        if (o == null) {
            val fields = newEventFields(form.title.trim(), form.start(), form.end(), form.allDay, tz).toMutableMap()
            fields["rrule"] = rrule
            form.location.trim().takeIf { it.isNotEmpty() }?.let { fields["location"] = it }
            form.url.trim().takeIf { it.isNotEmpty() }?.let { fields["url"] = it }
            fields["notes"] = form.notes
            form.travel?.let { fields["travel_min"] = it }
            cvm.createEvent(form.calendarId, fields.toPatch(), form.alarms)
            onDone(); return
        }
        val b = base!!
        val patch = mutableMapOf<String, Any?>()
        if (form.title != b.title) patch["title"] = form.title.trim()
        if (form.start() != b.start() || form.allDay != b.allDay) { patch["start"] = form.start(); patch["start_tz"] = if (form.allDay) null else (o.startTz ?: tz) }
        if (form.end() != b.end() || form.allDay != b.allDay) { patch["end"] = form.end(); patch["end_tz"] = if (form.allDay) null else (o.endTz ?: tz) }
        if (form.allDay != b.allDay) patch["transparency"] = if (form.allDay) "free" else "busy"
        if (form.preset != b.preset || form.end != b.end || (form.preset != Preset.NONE && form.start() != b.start() && form.preset != Preset.CUSTOM)) patch["rrule"] = rrule
        if (form.location != b.location) patch["location"] = form.location.trim().ifEmpty { null }
        if (form.url != b.url) patch["url"] = form.url.trim().ifEmpty { null }
        if (form.notes != b.notes) patch["notes"] = form.notes
        if (form.travel != b.travel) patch["travel_min"] = form.travel
        // alarms are personal records of the master (D-092)
        if (form.alarms != b.alarms) {
            val old = d.alarmsOf(o.master.id)
            old.filter { it.offsetMin !in form.alarms }.forEach { cvm.setAlarm(o.master.id, o.master.calendarId, it.id, null, false, remove = true) }
            form.alarms.filter { a -> old.none { it.offsetMin == a } }.forEach { cvm.setAlarm(o.master.id, o.master.calendarId, null, it, false) }
        }
        val moving = form.calendarId != b.calendarId
        // a series asks first; the form stays open until it is answered, so a cancelled question loses nothing
        if (patch.isNotEmpty()) cvm.editOcc(o, patch.toPatch()) { if (moving) cvm.move(o, form.calendarId, it); onDone() }
        else { if (moving) cvm.move(o, form.calendarId); onDone() }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ if (dirty) confirm = true else onDone() }) { Ic(ic.x, description = stringResource(R.string.cancel)) }
            Text(stringResource(if (isNew) R.string.cal_new_event else R.string.cal_edit_event), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
            Button(::save, Modifier.padding(end = 8.dp), enabled = form.valid() && form.calendarId.isNotEmpty() && (dirty || isNew)) { Text(stringResource(R.string.save)) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(5.dp).height(32.dp).clip(RoundedCornerShape(3.dp)).background(calColor(d.calMap[form.calendarId]?.color ?: o?.cal?.color)))
                TextField(
                    form.title, { set(form.copy(title = it.take(500))) }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.cal_title_hint), style = MaterialTheme.typography.titleLarge) },
                    textStyle = MaterialTheme.typography.titleLarge, singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                )
            }
            Grp {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { setAllDay(!form.allDay) }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(ic.clock, tint = scheme.onSurfaceVariant); Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.cal_all_day), Modifier.weight(1f)); Switch(form.allDay, { setAllDay(it) })
                }
                GrpDivider()
                DateTimeRow(stringResource(R.string.cal_starts), form.sd, form.sm, form.allDay, { nd ->
                    // moving the start keeps the length
                    val len = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(form.sd), LocalDate.parse(form.ed))
                    set(form.copy(sd = nd, ed = LocalDate.parse(nd).plusDays(len).toString()))
                }) { nm ->
                    val len = java.time.temporal.ChronoUnit.MINUTES.between(LocalDateTime.parse(form.start()), LocalDateTime.parse(form.end()))
                    val e = LocalDateTime.parse("${form.sd}T${"%02d:%02d".format(nm / 60, nm % 60)}").plusMinutes(len)
                    set(form.copy(sm = nm, ed = e.toLocalDate().toString(), em = e.hour * 60 + e.minute))
                }
                GrpDivider()
                DateTimeRow(stringResource(R.string.cal_ends), form.ed, form.em, form.allDay, { set(form.copy(ed = it)) }) { set(form.copy(em = it)) }
                if (!form.valid()) Text(stringResource(R.string.cal_end_before_start), Modifier.padding(start = 16.dp, bottom = 8.dp), color = scheme.error, style = MaterialTheme.typography.bodySmall)
                GrpDivider()
                Picker(ic.repeat, stringResource(R.string.cal_repeat), repeatLabel(ctx, form.preset, form.rrule, form.start(), null),
                    Preset.entries.filter { it != Preset.CUSTOM || form.preset == Preset.CUSTOM }.map { it to repeatLabel(ctx, it, form.rrule, form.start(), null) }) { set(form.copy(preset = it)) }
                if (form.preset != Preset.NONE) {
                    GrpDivider()
                    val endLabel = when (val e = form.end) { is RuleEnd.Until -> stringResource(R.string.cal_until, shortDate(LocalDate.parse(e.date.take(10)))); is RuleEnd.Count -> ctx.resources.getQuantityString(R.plurals.cal_times, e.n, e.n); else -> stringResource(R.string.cal_never) }
                    var untilPick by remember { mutableStateOf(false) }
                    Picker(R.drawable.ic_calendar, stringResource(R.string.cal_repeat_end), endLabel,
                        listOf("never" to stringResource(R.string.cal_never), "until" to stringResource(R.string.cal_on_date), "count" to ctx.resources.getQuantityString(R.plurals.cal_times, 10, 10))) {
                        when (it) { "never" -> set(form.copy(end = RuleEnd.Never)); "until" -> untilPick = true; else -> set(form.copy(end = RuleEnd.Count(10))) }
                    }
                    if (untilPick) DateDialog(LocalDate.parse(form.sd).plusMonths(3).toString(), { untilPick = false }) { set(form.copy(end = RuleEnd.Until(it))); untilPick = false }
                }
            }
            Grp {
                FieldRow(R.drawable.ic_map_pin, form.location, stringResource(R.string.cal_location)) { set(form.copy(location = it.take(1000))) }
                GrpDivider()
                FieldRow(ic.link, form.url, stringResource(R.string.cal_url), KeyboardOptions(keyboardType = KeyboardType.Uri)) { set(form.copy(url = it.take(2048))) }
            }
            Grp {
                // an invited guest edits the organizer's event in place: it cannot move to a calendar of theirs
                if (o == null || o.master.calendarId in d.calMap) {
                    val cal = d.calMap[form.calendarId]
                    Picker(R.drawable.ic_calendar, cal?.name ?: stringResource(R.string.cal_calendar), null, writable.map { it.id to it.name }, dot = cal?.color) { set(form.copy(calendarId = it)) }
                    GrpDivider()
                }
                val offsets = if (form.allDay) ALL_DAY_ALARMS else TIMED_ALARMS
                val none = stringResource(R.string.cal_none)
                if (form.alarms.isEmpty()) Picker(ic.bell, stringResource(R.string.cal_alarm), none, offsets.map { it to alarmLabel(ctx, it, form.allDay) }) { set(form.copy(alarms = listOf(it))) }
                form.alarms.forEachIndexed { i, cur ->
                    if (i > 0) GrpDivider()
                    Picker(ic.bell, alarmLabel(ctx, cur, form.allDay), null,
                        listOf<Pair<Int?, String>>(null to none) + offsets.filter { it == cur || it !in form.alarms }.map { it to alarmLabel(ctx, it, form.allDay) }, checked = { it == cur }) { a ->
                        set(form.copy(alarms = if (a == null) form.alarms - cur else (form.alarms - cur + a).sorted()))
                    }
                }
                val more = offsets.filter { it !in form.alarms }
                if (form.alarms.isNotEmpty() && form.alarms.size < 5 && more.isNotEmpty()) {
                    GrpDivider()
                    Picker(ic.plus, stringResource(R.string.cal_alarm_add_more), null, more.map { it to alarmLabel(ctx, it, form.allDay) }, action = true) { set(form.copy(alarms = (form.alarms + it).sorted())) }
                }
                if (!form.allDay) {
                    GrpDivider()
                    Picker(R.drawable.ic_car, stringResource(R.string.cal_travel), form.travel?.let { stringResource(R.string.cal_travel_n, it) } ?: stringResource(R.string.cal_none),
                        listOf<Pair<Int?, String>>(null to stringResource(R.string.cal_none)) + TRAVEL.map { it to stringResource(R.string.cal_travel_n, it) }) { set(form.copy(travel = it)) }
                }
            }
            Grp { FieldRow(R.drawable.ic_notes, form.notes, stringResource(R.string.notes), KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), lines = 4) { set(form.copy(notes = it.take(20_000))) } }
            Text(stringResource(R.string.cal_zone, ZoneId.systemDefault().id), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 24.dp))
        }
    }
    if (confirm) AlertDialog(
        { confirm = false },
        title = { Text(stringResource(R.string.cal_discard_title)) },
        confirmButton = { TextButton({ confirm = false; onDone() }) { Text(stringResource(R.string.cal_discard), color = scheme.error) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cal_keep_editing)) } },
    )
}

/** A text field that reads as a row of its group. */
@Composable
private fun FieldRow(icon: Int, value: String, hint: String, keyboard: KeyboardOptions = KeyboardOptions.Default, lines: Int = 1, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = if (lines > 1) Alignment.Top else Alignment.CenterVertically) {
        Ic(icon, Modifier.padding(top = if (lines > 1) 16.dp else 0.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        TextField(
            value, onChange, Modifier.weight(1f), placeholder = { Text(hint) }, singleLine = lines == 1, minLines = lines, keyboardOptions = keyboard,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
        )
    }
}

/** A label with the date and (unless all-day) the time as tonal chips. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DateTimeRow(label: String, date: String, minutes: Int, allDay: Boolean, onDate: (String) -> Unit, onTime: (Int) -> Unit) {
    var dPick by remember { mutableStateOf(false) }
    var tPick by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ dPick = true }, shape = RoundedCornerShape(8.dp)) { Text(shortDate(LocalDate.parse(date))) }
            if (!allDay) FilledTonalButton({ tPick = true }, shape = RoundedCornerShape(8.dp)) { Text(hm(minutes)) }
        }
    }
    if (dPick) DateDialog(date, { dPick = false }) { onDate(it); dPick = false }
    if (tPick) {
        val st = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = android.text.format.DateFormat.is24HourFormat(LocalContext.current))
        AlertDialog({ tPick = false }, text = { TimePicker(st) },
            confirmButton = { TextButton({ onTime(st.hour * 60 + st.minute); tPick = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton({ tPick = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(date: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val st = rememberDatePickerState(LocalDate.parse(date.take(10)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(onDismiss, confirmButton = {
        TextButton({ st.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) } ?: onDismiss() }) { Text(stringResource(R.string.ok)) }
    }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } }) { DatePicker(st) }
}

/** A row that opens a menu of choices. */
@Composable
private fun <T> Picker(icon: Int, label: String, value: String?, options: List<Pair<T, String>>, dot: String? = null, action: Boolean = false, checked: (T) -> Boolean = { false }, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = true }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // a calendar's row leads with its colour instead of an icon
            val tint = if (action) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            if (dot != null) Box(Modifier.padding(horizontal = 6.dp).size(12.dp).clip(CircleShape).background(calColor(dot))) else Ic(icon, tint = tint)
            Spacer(Modifier.width(16.dp))
            Text(label, if (value == null) Modifier.weight(1f) else Modifier.padding(end = 12.dp), color = if (action) tint else Color.Unspecified)
            if (value != null) Text(value, Modifier.weight(1f).padding(end = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            if (!action) Ic(ic.chevronDown, tint = MaterialTheme.colorScheme.primary, size = 18.dp)
        }
        DropdownMenu(open, { open = false }, Modifier.align(Alignment.TopEnd)) {
            for ((v, l) in options) DropdownMenuItem({ Text(l) }, { open = false; onPick(v) }, trailingIcon = { if (checked(v)) Ic(ic.check) })
        }
    }
}
