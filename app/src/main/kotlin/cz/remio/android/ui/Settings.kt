package cz.remio.android.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.remio.android.BuildConfig
import cz.remio.android.CalTab
import cz.remio.android.CalendarViewModel
import cz.remio.android.MainViewModel
import cz.remio.android.R
import cz.remio.android.auth.Auth
import cz.remio.android.push.Push
import cz.remio.android.reminders.PermissionState
import cz.remio.android.reminders.Permissions
import cz.remio.core.net.AppPassword
import cz.remio.core.notes.NotesApi
import cz.remio.core.notes.NotesStore
import cz.remio.core.push.PushMethod
import cz.remio.core.push.PushMode
import cz.remio.core.sync.SyncState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/*
 * Settings in categories (artifact page "Nastavení", D-121): a short list with the state of each category, and a page for each.
 * On the phone a page covers the list, on wide layouts the list stays on the left and the page sits beside it.
 */

/** A Tabler icon chosen by name, for rows whose icon is not one of the few bundled as drawables. */
@Composable
fun NamedIcon(name: String, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, size: androidx.compose.ui.unit.Dp = 24.dp) {
    val icon = rememberTabler()?.get(name)
    if (icon != null) TablerIcon(icon, tint = tint, size = size) else Spacer(Modifier.size(size))
}

/** A page of the settings: "set:<name>". Without [onBack] (wide layouts) the list beside it is the way out. */
@Composable
fun SettingsPage(page: String, vm: MainViewModel, cvm: CalendarViewModel, onOpen: (String) -> Unit, onBack: (() -> Unit)?) {
    when (page) {
        "notes" -> NotesSettings(vm, onOpen, onBack)
        "calendar" -> CalendarSettings(vm, cvm, onOpen, onBack)
        "sync" -> SyncSettings(vm, cvm, onOpen, onBack)
        "caldav" -> AppPasswordsScreen(cvm, onBack)
        "app" -> AppSettings(vm, onBack)
        else -> ReminderSettings(vm, onOpen, onBack)
    }
}

/** The list and the open page side by side (Fold, tablets). Another category replaces the page without animation. */
@Composable
fun SettingsWide(vm: MainViewModel, cvm: CalendarViewModel, selected: String, onOpen: (String) -> Unit, page: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val list = minOf(340.dp, maxWidth * .45f)
    Row {
        Box(Modifier.width(list).fillMaxHeight()) { SettingsScreen(vm, onOpen, cvm, selected) }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.weight(1f).fillMaxHeight()) { page() }
    }
}

/** The main list: who is signed in and the categories with what they are set to. [selected] is the open one on wide layouts. */
@Composable
fun SettingsScreen(vm: MainViewModel, onOpen: (String) -> Unit, cvm: CalendarViewModel, selected: String? = null) {
    val auth by vm.auth.collectAsStateWithLifecycle()
    val a = auth as? Auth.LoggedIn
    val warnings = rememberPermissions().missing
    val defaultView by cvm.defaultView.collectAsStateWithLifecycle()
    val preferred by cvm.preferredCalendar.collectAsStateWithLifecycle()
    val calData by cvm.data.collectAsStateWithLifecycle()
    val calendar = calData?.calendars?.find { it.id == preferred && it.canEdit }?.name
    LaunchedEffect(Unit) { cvm.refreshPrefs() }

    @Composable
    fun row(dest: String, icon: @Composable (Color) -> Unit, title: Int, sub: String, warn: Boolean = false, trailing: (@Composable RowScope.() -> Unit)? = null) = Fr(
        title = stringResource(title), sub = sub, subColor = if (warn) warningText() else MaterialTheme.colorScheme.onSurfaceVariant, onClick = { onOpen(dest) },
        modifier = category(dest, selected), leading = { Circle(icon) }, trailing = trailing ?: { Chevron() },
    )

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.settings), Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Grp {
            Fr(
                title = a?.name.orEmpty(), sub = a?.email ?: host(a), subColor = MaterialTheme.colorScheme.onSurfaceVariant, onClick = { onOpen("account:") },
                modifier = category("account:", selected), leading = { Avatar(a?.name?.ifBlank { "?" } ?: "?", 48) }, trailing = { Chevron() },
            )
        }
        Grp {
            row("set:reminders", { Ic(ic.bell, tint = it, size = 22.dp) }, R.string.reminders, if (warnings > 0) warningLine(warnings) else stringResource(R.string.reminders_ok), warnings > 0,
                if (warnings > 0) ({ Badge(warnings) }) else null)
            GrpDivider()
            row("set:notes", { Ic(ic.file, tint = it, size = 22.dp) }, R.string.notes_title, stringResource(R.string.set_notes_sub))
            GrpDivider()
            row("set:calendar", { Ic(ic.cal, tint = it, size = 22.dp) }, R.string.cal_section,
                stringResource(viewLabel(defaultView)).let { if (calendar == null) it else stringResource(R.string.set_calendar_sub, it, calendar) })
        }
        Grp { row("set:sync", { Ic(ic.refresh, tint = it, size = 22.dp) }, R.string.sync_section, syncLine(vm)) }
        Grp { row("set:app", { NamedIcon("settings", it, 22.dp) }, R.string.set_app, stringResource(R.string.set_app_sub)) }
        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderSettings(vm: MainViewModel, onOpen: (String) -> Unit, onBack: (() -> Unit)?) = SubPage(stringResource(R.string.reminders), onBack) {
    val allDay by vm.settings.allDayTime.collectAsStateWithLifecycle()
    val notifyAssigned by vm.settings.notifyAssigned.collectAsStateWithLifecycle()
    val data by vm.data.collectAsStateWithLifecycle()
    val perm = rememberPermissions()
    val warnings = perm.missing
    val onSv = MaterialTheme.colorScheme.onSurfaceVariant
    var timeDialog by remember { mutableStateOf(false) }

    SubLabel(R.string.set_notifications)
    Grp {
        Fr(ic.clock, stringResource(R.string.all_day_time), onClick = { timeDialog = true }) { Value(allDay, chevron = false) }
        GrpDivider()
        SwitchRow(notifyAssigned, { vm.setNotifyAssigned(it) }, stringResource(R.string.notify_assigned), stringResource(R.string.notify_assigned_sub)) { Ic(ic.user, tint = onSv) }
    }
    SubLabel(R.string.set_on_time)
    Grp {
        Fr(ic.alert, stringResource(R.string.reminders_diagnostics), if (warnings > 0) warningLine(warnings) else stringResource(R.string.reminders_ok),
            subColor = if (warnings > 0) warningText() else onSv, onClick = { onOpen("reminders:") }) { if (warnings > 0) Badge(warnings) else Chevron() }
        GrpDivider()
        Fr(ic.alarm, stringResource(R.string.urgent_alarms), stringResource(if (perm.fullScreen && perm.exactAlarms) R.string.allowed_alarm else R.string.not_allowed), subColor = onSv, onClick = { onOpen("reminders:") }) { Chevron() }
    }
    SubLabel(R.string.tasks)
    Grp {
        Fr(R.drawable.ic_hash, stringResource(R.string.tags), stringResource(R.string.set_tags_sub), subColor = onSv, onClick = { onOpen("tags:") }) { Chevron() }
        GrpDivider()
        Fr(ic.trash, stringResource(R.string.set_trash_tasks), trashLine(data?.trash?.size ?: 0), subColor = onSv, onClick = { onOpen("trash:") }) { Chevron() }
    }

    if (timeDialog) {
        val (h, m) = allDay.split(":").map { it.toIntOrNull() ?: 0 }
        val st = rememberTimePickerState(h, m, is24Hour = true)
        AlertDialog(
            { timeDialog = false }, text = { TimePicker(st) },
            confirmButton = { TextButton({ vm.setAllDayTime("%02d:%02d".format(Locale.ROOT, st.hour, st.minute)); timeDialog = false }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton({ timeDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun NotesSettings(vm: MainViewModel, onOpen: (String) -> Unit, onBack: (() -> Unit)?) = SubPage(stringResource(R.string.notes_title), onBack) {
    val auth = vm.auth.collectAsStateWithLifecycle().value as? Auth.LoggedIn ?: return@SubPage
    val store = remember(auth.conn) { NotesStore(NotesApi(auth.conn), vm.notesCache) }
    val scope = rememberCoroutineScope()
    val tree by store.tree.collectAsStateWithLifecycle()
    val trash by store.trash.collectAsStateWithLifecycle()
    val offline by store.offline.collectAsStateWithLifecycle()
    val error by store.error.collectAsStateWithLifecycle()
    var collectionDialog by remember { mutableStateOf(false) }
    val onSv = MaterialTheme.colorScheme.onSurfaceVariant
    LaunchedEffect(store) { store.refresh() }
    LaunchedEffect(error) { error?.let { vm.toast.value = notesError(it); store.clearError() } }
    val pickFile = rememberNotesImport(store) { vm.toast.value = R.string.notes_import_done }
    val writable = tree?.collections.orEmpty().filter { it.canEdit }

    SubLabel(R.string.set_content)
    Grp {
        Fr(ic.tag, stringResource(R.string.notes_prop_settings), stringResource(R.string.set_props_sub), subColor = onSv, onClick = { onOpen("notepage:props") }) { Chevron() }
        GrpDivider()
        Fr(ic.download, stringResource(R.string.notes_import), stringResource(R.string.set_import_sub), subColor = onSv, onClick = {
            // the import runs on the server, so it needs the connection
            if (offline || tree == null) { vm.toast.value = R.string.notes_err_network; scope.launch { store.refresh() } }
            else if (writable.isEmpty()) vm.toast.value = R.string.set_import_none
            else collectionDialog = true
        }) { Chevron() }
    }
    SubLabel(R.string.set_deleted)
    Grp { Fr(ic.trash, stringResource(R.string.set_trash_notes), trashLine(trash.collections.size + trash.nodes.size), subColor = onSv, onClick = { onOpen("notepage:trash") }) { Chevron() } }
    Note(stringResource(R.string.set_notes_offline))

    if (collectionDialog) ChoiceDialog(stringResource(R.string.set_import_to), writable.map { it.id to it.name }, null, { collectionDialog = false }) { pickFile(it) }
}

@Composable
private fun CalendarSettings(vm: MainViewModel, cvm: CalendarViewModel, onOpen: (String) -> Unit, onBack: (() -> Unit)?) = SubPage(stringResource(R.string.cal_section), onBack) {
    val defaultView by cvm.defaultView.collectAsStateWithLifecycle()
    val preferred by cvm.preferredCalendar.collectAsStateWithLifecycle()
    val calData by cvm.data.collectAsStateWithLifecycle()
    val mirrored by vm.settings.mirrored.collectAsStateWithLifecycle()
    val writable = calData?.calendars.orEmpty().filter { it.canEdit }
    val shown = calData?.calendars.orEmpty().filter { it.id in mirrored }.joinToString(", ") { it.name }.ifEmpty { stringResource(R.string.mirror_none) }
    val chosen = writable.find { it.id == preferred }
    val failed = { vm.toast.value = R.string.err_generic }
    val onSv = MaterialTheme.colorScheme.onSurfaceVariant
    var viewDialog by remember { mutableStateOf(false) }
    var calendarDialog by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { cvm.refreshPrefs() }

    SubLabel(R.string.set_view)
    Grp { Fr(ic.cal, stringResource(R.string.set_cal_view), onClick = { viewDialog = true }) { Value(stringResource(viewLabel(defaultView)), chevron = false) } }
    SubLabel(R.string.set_new_events)
    Grp {
        Fr(title = stringResource(R.string.set_cal_default), onClick = { calendarDialog = true }, leading = {
            Box(Modifier.size(24.dp), Alignment.Center) { Box(Modifier.size(14.dp).clip(CircleShape).background(chosen?.let { calColor(it.color) } ?: MaterialTheme.colorScheme.primary)) }
        }) { Text(chosen?.name ?: stringResource(R.string.set_cal_first), Modifier.widthIn(max = 160.dp), style = MaterialTheme.typography.bodyMedium, color = onSv) }
    }
    Note(stringResource(R.string.set_cal_note))
    SubLabel(R.string.set_related)
    Grp { Fr(R.drawable.ic_device_mobile, stringResource(R.string.mirror_calendars), stringResource(R.string.set_mirror_elsewhere, shown), subColor = onSv, onClick = { onOpen("set:sync") }) { Chevron() } }

    if (viewDialog) ChoiceDialog(
        stringResource(R.string.set_cal_view), CalTab.entries.map { it to stringResource(viewLabel(it.name)) },
        CalTab.entries.firstOrNull { it.name.equals(defaultView, ignoreCase = true) }, { viewDialog = false },
    ) { cvm.setDefaultView(it, failed) }
    if (calendarDialog) ChoiceDialog(
        stringResource(R.string.set_cal_default), listOf<Pair<String?, String>>(null to stringResource(R.string.set_cal_first)) + writable.map { it.id to it.name },
        chosen?.id, { calendarDialog = false },
    ) { cvm.setPreferredCalendar(it, failed) }
}

@Composable
private fun SyncSettings(vm: MainViewModel, cvm: CalendarViewModel, onOpen: (String) -> Unit, onBack: (() -> Unit)?) = SubPage(stringResource(R.string.sync_section), onBack) {
    val ctx = LocalContext.current
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val autoSync by vm.settings.autoSync.collectAsStateWithLifecycle()
    val pushMode by vm.settings.pushMode.collectAsStateWithLifecycle()
    val pushRev by vm.pushRevision.collectAsStateWithLifecycle()
    val push = remember(pushMode, pushRev) { PushInfo(Push.method(ctx), Push.fcmAvailable(ctx), Push.distributors(ctx), Push.distributor(ctx)) }
    val calendarOn by vm.settings.calendarEnabled.collectAsStateWithLifecycle()
    val mirrored by vm.settings.mirrored.collectAsStateWithLifecycle()
    val mirrorRemind by vm.settings.mirrorRemind.collectAsStateWithLifecycle()
    val calData by cvm.data.collectAsStateWithLifecycle()
    val shownOnPhone = calData?.calendars.orEmpty().filter { it.id in mirrored }
    val onSv = MaterialTheme.colorScheme.onSurfaceVariant
    var pushDialog by remember { mutableStateOf(false) }
    var distributorDialog by remember { mutableStateOf(false) }
    var mirrorDialog by remember { mutableStateOf(false) }
    var remindDialog by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<AppPassword>?>(null) }
    LaunchedEffect(Unit) { (cvm.appPasswords() as? CalendarViewModel.Result.Ok)?.let { apps = it.v.items } }
    val calendarAccess = arrayOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR)
    val askMirror = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.all { it }) mirrorDialog = true else vm.toast.value = R.string.cal_denied }
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.all { it }) vm.setCalendar(true) else vm.toast.value = R.string.cal_denied }

    // with large text a button or value beside the text would leave it no room, so they go below it
    val large = LocalDensity.current.fontScale > 1.3f

    Grp(Modifier.padding(top = 4.dp)) {
        val ago = lastSync(vm)
        val run: @Composable (Modifier) -> Unit = { m -> FilledTonalButton({ vm.sync() }, m, enabled = sync != SyncState.Syncing) { Text(stringResource(R.string.set_sync_run)) } }
        Fr(
            title = syncTitle(sync, pending), sub = ago?.replaceFirstChar { it.titlecase() }, subColor = onSv,
            leading = { Box(Modifier.size(24.dp), Alignment.Center) { Box(Modifier.size(10.dp).clip(CircleShape).background(syncColor(sync, pending))) } },
            trailing = if (large) null else ({ run(Modifier) }),
        )
        if (large) run(Modifier.padding(start = 56.dp, bottom = 8.dp))
        GrpDivider()
        SwitchRow(autoSync, { vm.settings.setAutoSync(it) }, stringResource(R.string.sync_auto), stringResource(R.string.sync_auto_text)) { Ic(ic.refresh, tint = onSv) }
        GrpDivider()
        Fr(title = stringResource(R.string.push), sub = when (push.method) {
            PushMethod.FCM -> stringResource(R.string.push_via_fcm)
            PushMethod.UNIFIED_PUSH -> stringResource(R.string.push_via_up, appLabel(ctx, push.distributor))
            PushMethod.NONE -> stringResource(if (pushMode == PushMode.UNIFIED_PUSH) R.string.push_no_distributor else R.string.push_none)
        }, subColor = onSv, onClick = { pushDialog = true }, leading = { NamedIcon("broadcast") }, trailing = if (large) null else ({ Value(stringResource(pushModeLabel(pushMode)), chevron = false) }))
        if (push.method == PushMethod.UNIFIED_PUSH && push.distributors.size > 1) {
            GrpDivider()
            Fr(title = stringResource(R.string.push_distributor), onClick = { distributorDialog = true }, leading = { Spacer(Modifier.size(24.dp)) }) { Value(appLabel(ctx, push.distributor), chevron = false) }
        }
    }
    SubLabel(R.string.set_phone_apps)
    Grp {
        Fr(ic.cal, stringResource(R.string.mirror_calendars), shownOnPhone.joinToString(", ") { it.name }.ifEmpty { stringResource(R.string.mirror_none) }, subColor = onSv, onClick = {
            if (vm.mirror.hasPermission()) mirrorDialog = true else askMirror.launch(calendarAccess)
        }) { Chevron() }
        GrpDivider()
        if (shownOnPhone.isNotEmpty()) {
            Fr(ic.bell, stringResource(R.string.mirror_remind), stringResource(R.string.set_mirror_remind_sub), subColor = onSv, onClick = { remindDialog = true }) {
                Text(stringResource(if (mirrorRemind) R.string.mirror_remind_both else R.string.mirror_remind_app), Modifier.widthIn(max = 120.dp), style = MaterialTheme.typography.bodyMedium, color = onSv)
            }
            GrpDivider()
        }
        SwitchRow(calendarOn, { on ->
            if (!on) vm.setCalendar(false) else if (vm.calendar.hasPermission()) vm.setCalendar(true) else askCalendar.launch(calendarAccess)
        }, stringResource(R.string.cal_mirror), stringResource(R.string.cal_mirror_text)) { Ic(ic.list, tint = onSv) }
    }
    SubLabel(R.string.set_other_devices)
    Grp {
        val connected = apps.orEmpty()
        Fr(ic.link, stringResource(R.string.app_passwords), when {
            connected.isEmpty() -> stringResource(R.string.app_passwords_sub)
            else -> pluralStringResource(R.plurals.app_passwords_count, connected.size, connected.size) + " · " + connected.take(3).joinToString(", ") { it.name }
        }, subColor = onSv, onClick = { onOpen("set:caldav") }) { Chevron() }
    }

    if (mirrorDialog) AlertDialog(
        { mirrorDialog = false }, title = { Text(stringResource(R.string.mirror_calendars)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.mirror_note), style = MaterialTheme.typography.bodySmall, color = onSv)
                for (c in calData?.calendars.orEmpty()) {
                    val on = c.id in mirrored
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Checkbox) { vm.settings.setMirrored(if (on) mirrored - c.id else mirrored + c.id) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(c.name)
                            if (!c.canEdit) Text(stringResource(R.string.mirror_read_only), style = MaterialTheme.typography.bodySmall, color = onSv)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ mirrorDialog = false }) { Text(stringResource(R.string.ok)) } },
    )
    if (remindDialog) ChoiceDialog(
        stringResource(R.string.mirror_remind), listOf(false to stringResource(R.string.mirror_remind_app), true to stringResource(R.string.mirror_remind_both)),
        mirrorRemind, { remindDialog = false },
    ) { vm.settings.setMirrorRemind(it) }
    if (pushDialog) AlertDialog(
        { pushDialog = false }, title = { Text(stringResource(R.string.push)) },
        text = {
            Column {
                PushMode.entries.forEach { m ->
                    val available = when (m) { PushMode.AUTO -> true; PushMode.FCM -> push.fcmAvailable; PushMode.UNIFIED_PUSH -> push.distributors.isNotEmpty() }
                    TextButton({ vm.setPushMode(m); pushDialog = false }, enabled = available || m == pushMode) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(stringResource(pushModeLabel(m)), color = if (m == pushMode) MaterialTheme.colorScheme.primary else if (available) MaterialTheme.colorScheme.onSurface else onSv)
                            if (!available) Text(stringResource(if (m == PushMode.UNIFIED_PUSH) R.string.push_no_distributor else R.string.push_unavailable), style = MaterialTheme.typography.bodySmall, color = onSv)
                        }
                    }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton({ pushDialog = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (distributorDialog) ChoiceDialog(stringResource(R.string.push_distributor), push.distributors.map { it to appLabel(ctx, it) }, push.distributor, { distributorDialog = false }) { vm.setPushDistributor(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppSettings(vm: MainViewModel, onBack: (() -> Unit)?) = SubPage(stringResource(R.string.set_app), onBack) {
    val ctx = LocalContext.current
    val auth by vm.auth.collectAsStateWithLifecycle()
    val a = auth as? Auth.LoggedIn
    val dynamic by vm.settings.dynamicColors.collectAsStateWithLifecycle()
    val theme by vm.settings.theme.collectAsStateWithLifecycle()
    val onSv = MaterialTheme.colorScheme.onSurfaceVariant

    SubLabel(R.string.look_and_language)
    Grp {
        SwitchRow(dynamic, { vm.settings.setDynamicColors(it) }, stringResource(R.string.dynamic_colors), stringResource(R.string.dynamic_colors_text)) { NamedIcon("droplet") }
        GrpDivider()
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                NamedIcon("moon")
                Text(stringResource(R.string.theme), style = MaterialTheme.typography.bodyLarge)
            }
            val options = listOf("system" to R.string.set_theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { i, (value, label) ->
                    SegmentedButton(theme == value, { vm.settings.setTheme(value) }, SegmentedButtonDefaults.itemShape(i, options.size), icon = {}) { Text(stringResource(label), maxLines = 1) }
                }
            }
        }
        GrpDivider()
        val canChoose = Build.VERSION.SDK_INT >= 33
        Fr(
            title = stringResource(R.string.language), sub = androidx.compose.ui.text.intl.Locale.current.platformLocale.let { it.getDisplayLanguage(it) }.replaceFirstChar { it.titlecase() }, subColor = onSv,
            onClick = if (canChoose) ({ open(ctx, Intent(Settings.ACTION_APP_LOCALE_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}"))) }) else null,
            leading = { NamedIcon("language") }, trailing = if (canChoose) ({ NamedIcon("external-link", size = 20.dp) }) else null,
        )
    }
    SubLabel(R.string.server)
    Grp { Fr(R.drawable.ic_server, host(a), if (a?.serverUrl?.startsWith("https://") == true) stringResource(R.string.set_https) else null, subColor = onSv) }
    SubLabel(R.string.set_about)
    Grp {
        Fr(title = stringResource(R.string.set_version), leading = { NamedIcon("info-circle") }) { Value(BuildConfig.VERSION_NAME, chevron = false) }
        if (a != null) {
            GrpDivider()
            Fr(title = stringResource(R.string.set_privacy), onClick = { open(ctx, Intent(Intent.ACTION_VIEW, android.net.Uri.parse(a.serverUrl.trimEnd('/') + "/privacy"))) }, leading = { NamedIcon("shield") }) { NamedIcon("external-link", size = 20.dp) }
        }
    }
}

// --- parts of the settings pages ---

/** Title bar and scrolling content of a page. */
@Composable
fun SubPage(title: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onBack) { Ic(ic.back, tint = MaterialTheme.colorScheme.onSurfaceVariant, description = stringResource(R.string.back)) }
        Text(title, Modifier.padding(start = if (onBack != null) 4.dp else 24.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        content()
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun SubLabel(text: Int) = SectionLabel(stringResource(text), Modifier.padding(start = 16.dp).semantics { heading() }, height = 36.dp, bottom = 6.dp)

@Composable
private fun Chevron() = Ic(ic.chevron, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp)

/** A row that is one switch: the whole width toggles it and a screen reader reads it as one control. */
@Composable
private fun SwitchRow(on: Boolean, set: (Boolean) -> Unit, title: String, sub: String, icon: @Composable () -> Unit) = Fr(
    title = title, sub = sub, subColor = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.toggleable(on, role = Role.Switch, onValueChange = set), leading = icon,
) { Switch(on, null) }

/** The tonal circle with a category's icon. */
@Composable
private fun Circle(icon: @Composable (Color) -> Unit) = Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) { icon(MaterialTheme.colorScheme.onPrimaryContainer) }

@Composable
private fun category(dest: String, selected: String?): Modifier {
    val base = Modifier.heightIn(min = 72.dp)
    if (selected == null) return base
    return (if (dest == selected) base.background(MaterialTheme.colorScheme.secondaryContainer) else base).semantics { this.selected = dest == selected }
}

@Composable
private fun isDark() = MaterialTheme.colorScheme.background.luminance() < .5f

@Composable
private fun warningText() = if (isDark()) Color(0xFFFFCF8A) else Color(0xFF8A4B00)

@Composable
private fun warningLine(count: Int) = pluralStringResource(R.plurals.set_warnings, count, count)

/** How many things hold reminders back; the text beside it says so in words. */
@Composable
private fun Badge(count: Int) = Box(
    Modifier.heightIn(min = 24.dp).widthIn(min = 24.dp).clip(CircleShape).background(if (isDark()) Color(0xFF5C3300) else Color(0xFFFFDCBE)).padding(horizontal = 7.dp).semantics(mergeDescendants = false) {}, Alignment.Center,
) { Text("$count", style = MaterialTheme.typography.labelLarge, color = if (isDark()) Color(0xFFFFDCBE) else Color(0xFF6A3500)) }

private val PermissionState.missing get() = listOf(notifications, exactAlarms, fullScreen, unrestrictedBattery).count { !it }

/** What the system allows now; read again after returning from its settings. */
@Composable
private fun rememberPermissions(): PermissionState {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(Permissions.state(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state = Permissions.state(ctx) }
    return state
}

@Composable
private fun trashLine(count: Int) = if (count == 0) stringResource(R.string.trash_empty) else pluralStringResource(R.plurals.set_trash_summary, count, count)

private fun host(a: Auth.LoggedIn?) = a?.serverUrl.orEmpty().substringAfter("://")

private fun open(ctx: Context, intent: Intent) { runCatching { ctx.startActivity(intent) } }

/** "2 minutes ago", refreshed while on screen; null until the first sync. */
@Composable
private fun lastSync(vm: MainViewModel): String? {
    val at by vm.lastSync.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(at) { while (true) { now = System.currentTimeMillis(); delay(20_000) } }
    val t = at ?: return null
    if (now - t < DateUtils.MINUTE_IN_MILLIS) return stringResource(R.string.set_just_now)
    return DateUtils.getRelativeTimeSpanString(t, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

@Composable
private fun syncTitle(sync: SyncState, pending: Int) = when (sync) {
    SyncState.Syncing -> stringResource(R.string.syncing)
    SyncState.Offline -> stringResource(R.string.offline)
    SyncState.AuthRequired -> stringResource(R.string.login_again_title)
    is SyncState.Failed -> stringResource(R.string.sync_failed, sync.code)
    SyncState.Idle -> if (pending > 0) stringResource(R.string.sync_pending, pending) else stringResource(R.string.synced)
}

/** The state in one line for the main list: with the time only when everything is synced. */
@Composable
private fun syncLine(vm: MainViewModel): String {
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val title = syncTitle(sync, pending)
    val ago = lastSync(vm)
    return if (sync == SyncState.Idle && pending == 0 && ago != null) "$title $ago" else title
}

@Composable
private fun syncColor(sync: SyncState, pending: Int) = when {
    sync is SyncState.Failed || sync == SyncState.AuthRequired -> MaterialTheme.colorScheme.error
    sync == SyncState.Offline || pending > 0 -> warningText()
    sync == SyncState.Syncing -> MaterialTheme.colorScheme.primary
    else -> Color(0xFF1B8A3D)
}

private fun viewLabel(view: String) = when (view.lowercase(Locale.ROOT)) {
    "agenda" -> R.string.cal_agenda
    "day" -> R.string.cal_day
    "month" -> R.string.cal_month
    "year" -> R.string.cal_year
    else -> R.string.cal_week
}

/** One choice out of a few, the current one in the primary colour; picking closes it. */
@Composable
private fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, selected: T?, onDismiss: () -> Unit, onPick: (T) -> Unit) = AlertDialog(
    onDismiss, title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for ((value, label) in options) TextButton({ onPick(value); onDismiss() }) {
                Text(label, Modifier.fillMaxWidth(), color = if (value == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }
    },
    confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
)

/** Picks a Markdown file or a ZIP and imports it into the collection the returned function gets. */
@Composable
fun rememberNotesImport(store: NotesStore, onDone: () -> Unit): (String) -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var into by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = into; into = null
        if (uri != null && target != null) scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() } ?: return@launch
            val name = ctx.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null } ?: "import.md"
            runCatching { store.api.import(target, null, name, bytes) }.onSuccess { onDone() }.onFailure { store.report(it) }
            store.refresh()
        }
    }
    return { into = it; pick.launch("*/*") }
}

private data class PushInfo(val method: PushMethod, val fcmAvailable: Boolean, val distributors: List<String>, val distributor: String?)

private fun pushModeLabel(m: PushMode) = when (m) {
    PushMode.AUTO -> R.string.push_auto
    PushMode.FCM -> R.string.push_fcm
    PushMode.UNIFIED_PUSH -> R.string.push_unifiedpush
}

/** A distributor's name as the launcher shows it (ntfy, …), or its package when it cannot be read. */
private fun appLabel(ctx: Context, pkg: String?): String {
    if (pkg == null) return ""
    return runCatching { ctx.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg)
}
