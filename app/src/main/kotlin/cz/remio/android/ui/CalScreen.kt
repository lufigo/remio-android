package cz.remio.android.ui

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.ZoneId
import java.time.YearMonth
import java.time.LocalTime
import java.time.LocalDateTime
import cz.remio.core.calendar.toPatch
import cz.remio.core.calendar.newEventFields
import cz.remio.android.CalSection
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.border
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.remio.android.CalData
import cz.remio.android.CalTab
import cz.remio.android.CalendarViewModel
import cz.remio.android.MainViewModel
import cz.remio.android.R
import cz.remio.core.calendar.CAL_COLORS
import cz.remio.core.calendar.CalendarT
import cz.remio.core.calendar.Occ
import cz.remio.core.calendar.Role
import cz.remio.core.calendar.Scope
import java.time.LocalDate

/** Destination of an occurrence: "event:<id>@<recurrence id>" (the recurrence id may hold colons, never "@"). */
fun eventDest(o: Occ) = "event:${o.master.id}@${o.recurrenceId ?: ""}"
fun parseEventArg(arg: String): Pair<String, String?> = arg.substringBefore("@") to arg.substringAfter("@", "").ifEmpty { null }

/**
 * The calendar module (D-099): the switcher, the month and the five views on top, Calendar, Bookings and Free time at the
 * bottom. With [rail] the navigation and "new" live in the app's rail and the screen draws neither.
 */
@Composable
fun CalendarScreen(
    vm: MainViewModel, onOpen: (String) -> Unit, onModule: (Module) -> Unit, onSearch: () -> Unit, onSettings: () -> Unit,
    notify: (String, () -> Unit) -> Unit, rail: Boolean = false, selected: String? = null, cvm: CalendarViewModel = hiltViewModel(),
) {
    val d = cvm.data.collectAsStateWithLifecycle().value
    val tab by cvm.tab.collectAsStateWithLifecycle()
    val section by cvm.section.collectAsStateWithLifecycle()
    val pending by cvm.bookingPending.collectAsStateWithLifecycle()
    val dayS by cvm.day.collectAsStateWithLifecycle()
    val day = LocalDate.parse(dayS)
    val motion = LocalMotionOn.current
    val ctx = LocalContext.current
    var today by rememberSaveable { mutableIntStateOf(0) }
    /** The new event of a long press, "date|minutes", while the quick sheet is open. */
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    val tasks = remember(cvm) { TaskHooks(open = { onOpen("caltask:${it.id}") }, toggle = { cvm.toggleTask(it) }) }
    // a move the user may not make slides back with a message (D-102)
    val move: (Occ, Long) -> Boolean = { o, by ->
        if (d != null && d.canEditOcc(o)) { cvm.moveBy(o, by); true }
        else { android.widget.Toast.makeText(ctx, R.string.cal_move_refused, android.widget.Toast.LENGTH_SHORT).show(); false }
    }
    val module: (Module) -> Unit = { CalPanel.open.value = false; onModule(it) }
    LaunchedEffect(section, BookingNav.stack.value.isEmpty()) { cvm.refreshBookingPending() }
    BackHandler(section != CalSection.CALENDAR) { cvm.section.value = CalSection.CALENDAR }
    val draftAt = draft?.let { LocalDate.parse(it.substringBefore("|")) to it.substringAfter("|").toInt() }
    val grid = GridHooks(
        open = { onOpen(eventDest(it)) }, new = { dd, min -> draft = "$dd|$min" }, tasks = tasks, move = move, selected = selected, draft = draftAt,
    )
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).statusBarsPadding()) {
                if (d == null) return@Column
                if (section == CalSection.CALENDAR) {
                    CalTopBar(tab, day, d.pendingInvites.isNotEmpty(), module, { cvm.day.value = LocalDate.now().toString(); today++ }, onSearch, { CalPanel.open.value = true })
                    ViewSwitcher(tab) { cvm.tab.value = it }
                    // switching views only cross-fades so the content does not jump (D-102)
                    Crossfade(tab, Modifier.weight(1f), animationSpec = tween(if (motion) 160 else 0), label = "calTab") { t ->
                        val select: (LocalDate) -> Unit = { cvm.day.value = it.toString() }
                        val openDay: (LocalDate) -> Unit = { select(it); cvm.tab.value = CalTab.DAY }
                        when (t) {
                            CalTab.AGENDA -> CalAgenda(d, day, today, { onOpen(eventDest(it)) }, tasks)
                            CalTab.DAY -> CalDay(d, day, select, grid)
                            CalTab.WEEK -> CalWeek(d, day, select, openDay, grid)
                            CalTab.MONTH -> CalMonth(d, day, select, openDay)
                            CalTab.YEAR -> CalYear(d, day, select) { m -> select(if (m == YearMonth.now()) LocalDate.now() else m.atDay(1)); cvm.tab.value = CalTab.MONTH }
                        }
                    }
                } else CompositionLocalProvider(LocalBkRoot provides { ModuleChip(Module.CALENDAR, module) }) {
                    Box(Modifier.weight(1f)) {
                        if (section == CalSection.BOOKINGS) BookingsScreen(d, cvm) {} else FreeTimeScreen(d, cvm) {}
                    }
                }
            }
            if (!rail) CalBottomBar(section, pending) { s ->
                if (s == CalSection.CALENDAR && section == s) { cvm.day.value = LocalDate.now().toString(); today++ }
                cvm.section.value = s
            }
        }
        if (!rail && d != null && section == CalSection.CALENDAR) FloatingActionButton(
            { onOpen("eventnew:${if (day == LocalDate.now()) "" else day.toString()}") },
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 96.dp).navigationBarsPadding(),
        ) { Ic(ic.plus, description = stringResource(R.string.cal_new_event)) }
        if (d != null && !rail) CalendarsPanel(d, cvm, CalPanel.open.value, { CalPanel.open.value = false }, notify, onOpen, onSettings)
    }
    if (d != null) {
        BookingsHost(d, cvm) { onOpen(it) }
        draftAt?.let { (date, min) ->
            QuickEventSheet(d, cvm, date, min, onTime = { draft = "$date|$it" }, onDismiss = { draft = null }) {
                draft = null; onOpen("eventnew:${date}T${"%02d:%02d".format(min / 60, min % 60)}")
            }
        }
    }
    ImportSheet(cvm, notify)
}

/** A new event from a long press on the grid: the name, when and where; "More options" opens the full form. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickEventSheet(d: CalData, cvm: CalendarViewModel, date: LocalDate, minutes: Int, onTime: (Int) -> Unit, onDismiss: () -> Unit, onMore: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var title by rememberSaveable { mutableStateOf("") }
    var calendarId by rememberSaveable { mutableStateOf(d.defaultCalendar?.id.orEmpty()) }
    var pickTime by remember { mutableStateOf(false) }
    var pickCal by remember { mutableStateOf(false) }
    val cal = d.calMap[calendarId]
    fun wall(min: Int) = LocalDateTime.of(date, LocalTime.of(0, 0)).plusMinutes(min.toLong()).toString().take(16)
    fun save() {
        cvm.createEvent(calendarId, newEventFields(title.trim(), wall(minutes), wall(minutes + 60), false, ZoneId.systemDefault().id).toPatch())
        onDismiss()
    }
    ModalBottomSheet(onDismiss, scrimColor = Color.Transparent) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(5.dp).height(36.dp).clip(RoundedCornerShape(3.dp)).background(calColor(cal?.color)))
                TextField(
                    title, { title = it.take(500) }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.cal_title_hint), style = MaterialTheme.typography.titleLarge) },
                    textStyle = MaterialTheme.typography.titleLarge, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (calendarId.isNotEmpty()) save() }),
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                )
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Ic(ic.clock, tint = scheme.onSurfaceVariant)
                Text(shortDate(date), Modifier.weight(1f).padding(start = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                FilledTonalButton({ pickTime = true }, shape = RoundedCornerShape(8.dp)) { Text("${hm(minutes)}–${hm((minutes + 60) % 1440)}") }
            }
            GrpDivider()
            Box {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { pickCal = true }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(horizontal = 6.dp).size(12.dp).clip(CircleShape).background(calColor(cal?.color)))
                    Text(cal?.name ?: "—", Modifier.weight(1f).padding(start = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Ic(ic.chevronDown, size = 20.dp, tint = scheme.onSurfaceVariant)
                }
                DropdownMenu(pickCal, { pickCal = false }) {
                    for (c in d.calendars.filter { it.canEdit }) DropdownMenuItem({ Text(c.name) }, { calendarId = c.id; pickCal = false })
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ cvm.draftTitle = title; onMore() }) { Text(stringResource(R.string.cal_more_options)) }
                Spacer(Modifier.width(8.dp))
                Button(::save, enabled = calendarId.isNotEmpty()) { Text(stringResource(R.string.save)) }
            }
        }
    }
    if (pickTime) {
        val st = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = android.text.format.DateFormat.is24HourFormat(LocalContext.current))
        AlertDialog({ pickTime = false }, text = { TimePicker(st) },
            confirmButton = { TextButton({ onTime(st.hour * 60 + st.minute); pickTime = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton({ pickTime = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** Opens the calendars panel: the eye in the top bar, on wide layouts too. */
object CalPanel { val open = mutableStateOf(false) }

/** Visible calendars (D-099): mine and shared with me, the checkbox shows or hides, a calendar's menu edits or deletes it. */
@Composable
fun CalendarsPanel(d: CalData, cvm: CalendarViewModel, open: Boolean, onClose: () -> Unit, notify: (String, () -> Unit) -> Unit, onOpen: (String) -> Unit, onSettings: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    BackHandler(open, onClose)
    val deletedMsg = stringResource(R.string.cal_deleted)
    var edit by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var addSheet by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<AddKind?>(null) }
    val importIcs = rememberIcsPicker(cvm)
    val share: (CalendarT) -> Unit = { onClose(); onOpen("calshare:${it.id}") }
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(scheme.scrim.copy(alpha = .32f)).clickable(onClickLabel = stringResource(R.string.close), onClick = onClose))
    }
    AnimatedVisibility(
        open, enter = slideInHorizontally(tween(Motion.SLOW, easing = Motion.EaseOut)) { -it },
        exit = slideOutHorizontally(tween(Motion.BASE, easing = Motion.EaseOut)) { -it },
    ) {
        Surface(Modifier.width(320.dp).fillMaxHeight(), color = scheme.surfaceContainerLow, shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                PendingInvites(d) { onClose(); onOpen(it) }
                val (mine, shared) = d.calendars.partition { it.role == Role.OWNER }
                if (mine.isNotEmpty()) PanelLabel(stringResource(R.string.cal_my))
                for (c in mine) CalRow(c, cvm) { edit = c.id }
                if (shared.isNotEmpty()) PanelLabel(stringResource(R.string.cal_shared))
                for (c in shared) CalRow(c, cvm) { edit = c.id }
                // tasks as a layer (D-094): per list, on this device only
                if (d.lists.isNotEmpty()) {
                    PanelLabel(stringResource(R.string.cal_tasks))
                    for (l in d.lists) {
                        val on = l.id !in d.tasksOff
                        val color = parseColor(l.color, scheme.primary)
                        Row(Modifier.fillMaxWidth().height(56.dp).clickable { cvm.setTaskLayer(l.id, !on) }.padding(start = 16.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(on, { cvm.setTaskLayer(l.id, it) }, colors = CheckboxDefaults.colors(checkedColor = color, uncheckedColor = color))
                            Text(l.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(stringResource(R.string.cal_tasks_note), Modifier.padding(start = 28.dp, end = 28.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth().height(56.dp).clickable { addSheet = true }.padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(ic.plus, tint = scheme.primary); Spacer(Modifier.width(16.dp)); Text(stringResource(R.string.cal_add_cal), color = scheme.primary)
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 28.dp), color = scheme.outlineVariant)
                // the calendar's screens carry no account button, so the settings are reached from here
                Row(Modifier.fillMaxWidth().height(56.dp).clickable { onClose(); onSettings() }.padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(ic.settings); Spacer(Modifier.width(16.dp)); Text(stringResource(R.string.settings))
                }
            }
        }
    }
    if (addSheet) AddCalendarSheet(
        onDismiss = { addSheet = false }, onNew = { addSheet = false; creating = true },
        onKind = { addSheet = false; adding = it }, onImport = { addSheet = false; onClose(); importIcs() },
    )
    adding?.let { k -> AddCalendarDialog(k, cvm, { adding = null }, onBack = { adding = null; addSheet = true }) { id -> adding = null; onClose(); onOpen("calshare:$id") } }
    if (creating) NewCalendarSheet(cvm.nextColor(), { creating = false }, { creating = false; addSheet = true }) { n, c, t, a -> cvm.createCalendar(n, c, t, a); creating = false }
    edit?.let { id -> d.calMap[id] }?.let { c ->
        CalSettingsSheet(c, cvm, onDismiss = { edit = null }, onShare = { edit = null; share(c) },
            onDelete = { edit = null; cvm.deleteCalendar(c); notify(deletedMsg.replace("%s", c.name)) { cvm.restoreCalendar(c) } })
    }
}

/** The ways to add a calendar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddCalendarSheet(onDismiss: () -> Unit, onNew: () -> Unit, onKind: (AddKind) -> Unit, onImport: () -> Unit) {
    ModalBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(stringResource(R.string.cal_add_cal), Modifier.padding(start = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
            val rows = listOf<Triple<Int, Pair<Int, Int>, () -> Unit>>(
                Triple(ic.plus, R.string.cal_new_calendar to R.string.cal_add_new_hint, onNew),
                Triple(R.drawable.ic_world, R.string.cal_add_sub to R.string.cal_add_sub_hint, { onKind(AddKind.SUBSCRIPTION) }),
                Triple(R.drawable.ic_gift, R.string.cal_add_holidays to R.string.cal_add_holidays_hint, { onKind(AddKind.HOLIDAYS) }),
                Triple(R.drawable.ic_server, R.string.cal_add_caldav to R.string.cal_add_caldav_hint, { onKind(AddKind.CALDAV) }),
                Triple(R.drawable.ic_file, R.string.cal_add_file to R.string.cal_add_file_hint, onImport),
            )
            rows.forEachIndexed { i, (icon, text, pick) ->
                if (i > 0) GrpDivider()
                Fr(icon, stringResource(text.first), sub = stringResource(text.second), subColor = MaterialTheme.colorScheme.onSurfaceVariant, onClick = pick, modifier = Modifier.padding(horizontal = 8.dp)) { Value("") }
            }
        }
    }
}

@Composable
private fun PanelLabel(text: String) = Text(text, Modifier.padding(start = 28.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

@Composable
private fun CalRow(c: CalendarT, cvm: CalendarViewModel, onSettings: () -> Unit) {
    val color = calColor(c.color)
    Row(Modifier.fillMaxWidth().height(56.dp).clickable { cvm.setHidden(c, !c.hidden) }.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(!c.hidden, { cvm.setHidden(c, !it) }, colors = CheckboxDefaults.colors(checkedColor = color, uncheckedColor = color))
        Text(c.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (c.syncError != null) Ic(ic.alert, size = 18.dp, tint = MaterialTheme.colorScheme.error, description = stringResource(R.string.cal_sync_failed))
        kindIcon(c.kind)?.let { Ic(it, Modifier.padding(start = 4.dp), size = 18.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (c.shared && c.role == Role.OWNER) Ic(ic.users, Modifier.padding(start = 4.dp), size = 18.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        when (c.role) {
            Role.BUSY -> RolePill(stringResource(R.string.cal_role_busy))
            Role.READ -> RolePill(stringResource(R.string.cal_role_read))
            else -> {}
        }
        IconButton(onSettings) { Ic(ic.dots, description = stringResource(R.string.cal_sharing_settings)) }
    }
}

@Composable
private fun RolePill(text: String) = Text(text, Modifier.padding(horizontal = 4.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)

/** A form in a bottom sheet: a cross, the title and the action on top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormSheet(title: String, onDismiss: () -> Unit, action: @Composable () -> Unit, full: Boolean = false, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (full) MaterialTheme.colorScheme.surface else BottomSheetDefaults.ContainerColor,
    ) {
        Column(Modifier.fillMaxWidth().then(if (full) Modifier.fillMaxHeight() else Modifier).navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack ?: onDismiss) { Ic(if (onBack != null) ic.back else ic.x, description = stringResource(if (onBack != null) R.string.back else R.string.cancel)) }
                Text(title, Modifier.weight(1f).padding(start = 4.dp, end = 8.dp), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                action()
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

/** The calendar colours as round swatches, the chosen one ringed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorSwatches(selected: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (hex in CAL_COLORS) {
            val on = hex == selected
            Box(
                Modifier.size(44.dp).clip(CircleShape).then(if (on) Modifier.border(2.dp, calColor(hex), CircleShape) else Modifier)
                    .selectable(on, role = SemanticsRole.RadioButton) { onPick(hex) }.semantics { contentDescription = hex }.padding(5.dp).clip(CircleShape).background(calColor(hex)),
                contentAlignment = Alignment.Center,
            ) { if (on) Ic(ic.check, size = 18.dp, tint = Color.White) }
        }
    }
}

/** A new calendar, with the alerts its new events start with (D-092). */
@Composable
fun NewCalendarSheet(initialColor: String, onDismiss: () -> Unit, onBack: () -> Unit, onSave: (String, String, Int?, Int?) -> Unit) {
    val ctx = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(initialColor) }
    var timed by remember { mutableStateOf<Int?>(-15) }
    var allDay by remember { mutableStateOf<Int?>(null) }
    FormSheet(
        stringResource(R.string.cal_new_calendar), onDismiss, full = true, onBack = onBack,
        action = { Button({ onSave(name, color, timed, allDay) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.cal_create)) } },
    ) {
        OutlinedTextField(name, { name = it.take(200) }, label = { Text(stringResource(R.string.cal_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        ColorSwatches(color) { color = it }
        CalLabel(stringResource(R.string.cal_defaults_head))
        Grp(bleed()) {
            PickRow(stringResource(R.string.cal_reminder), timed, listOf<Int?>(null) + TIMED_ALARMS, { m -> m?.let { alarmLabel(ctx, it, false) } ?: res.getString(R.string.cal_none) }, ic.bell) { timed = it }
            GrpDivider()
            PickRow(stringResource(R.string.cal_all_day_events), allDay, listOf<Int?>(null) + ALL_DAY_ALARMS, { m -> m?.let { alarmLabel(ctx, it, true) } ?: res.getString(R.string.cal_none) }, ic.cal) { allDay = it }
        }
    }
}

/** Groups carry their own side margin: inside a sheet, which already pads by 16 dp, they reach out to it. */
fun bleed(): Modifier = Modifier.layout { m, c ->
    val extra = 16.dp.roundToPx()
    val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * extra, maxWidth = c.maxWidth + 2 * extra))
    layout(c.maxWidth, p.height) { p.place(-extra, 0) }
}

/** The scope question of a series (D-103): a dialog with "Just this one" preselected, nothing risky by default. */
@Composable
fun SeriesDialog(cvm: CalendarViewModel) {
    val a = cvm.ask.collectAsStateWithLifecycle().value ?: return
    var scope by remember(a) { mutableStateOf(Scope.THIS) }
    AlertDialog(
        { cvm.answer(null) },
        title = { Text(stringResource(if (a.delete) R.string.cal_series_delete_title else R.string.cal_series_title)) },
        text = {
            Column(Modifier.selectableGroup()) {
                for ((value, label) in listOf(Scope.THIS to R.string.cal_this_one, Scope.FOLLOWING to R.string.cal_following, Scope.ALL to R.string.cal_all)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(scope == value, role = androidx.compose.ui.semantics.Role.RadioButton) { scope = value }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(scope == value, null)
                        Text(stringResource(label), Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton({ cvm.answer(scope) }) { Text(stringResource(if (a.delete) R.string.delete else R.string.save)) } },
        dismissButton = { TextButton({ cvm.answer(null) }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Fold inside and tablets (D-099): the calendar and the open event side by side. */
@Composable
fun CalendarWide(vm: MainViewModel, top: String, onOpen: (String) -> Unit, onClose: () -> Unit, onModule: (Module) -> Unit, onSearch: () -> Unit, onSettings: () -> Unit, notify: (String, () -> Unit) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val cvm: CalendarViewModel = hiltViewModel()
    val section by cvm.section.collectAsStateWithLifecycle()
    val layout = layoutFor(LocalConfiguration.current.screenWidthDp)
    // an unfolded screen held upright has room for the pane only once something is open
    val pane = kindOf(top) != "calendar" || (layout != Layout.MEDIUM && section == CalSection.CALENDAR)
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                CalendarScreen(vm, onOpen, onModule, onSearch, onSettings, notify, rail = true, selected = top.takeIf { kindOf(it) == "event" })
            }
            if (pane) Surface(
                Modifier.width(if (layout == Layout.LARGE) 400.dp else 340.dp).fillMaxHeight(), color = scheme.surfaceContainerLow,
                shape = RoundedCornerShape(topStart = 24.dp),
            ) {
                // the pane has the cards' own tone, so inside it they step one tone up
                // the detail changes only by cross-fading (D-102)
                MaterialTheme(colorScheme = scheme.copy(surfaceContainerLow = scheme.surfaceContainerHigh)) { Crossfade(top, animationSpec = tween(if (LocalMotionOn.current) Motion.FAST else 0), label = "calPane") { t ->
                    when (kindOf(t)) {
                        "event" -> EventDetailScreen(t.substringAfter(":"), onBack = onClose, onOpen = onOpen, notify = notify)
                        "eventedit", "eventnew" -> EventEditScreen(kindOf(t) == "eventnew", t.substringAfter(":"), onDone = onClose)
                        "caltask" -> DetailScreen(vm, t.substringAfter(":"), onBack = onClose, notify = notify, onOpen = onOpen)
                        "calshare" -> CalShareScreen(t.substringAfter(":"), onBack = onClose)
                        else -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(R.string.cal_select_event), color = scheme.onSurfaceVariant) }
                    }
                } }
            }
        }
        val d = cvm.data.collectAsStateWithLifecycle().value
        if (d != null) CalendarsPanel(d, cvm, CalPanel.open.value, { CalPanel.open.value = false }, notify, onOpen, onSettings)
    }
}
