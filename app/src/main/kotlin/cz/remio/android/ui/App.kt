package cz.remio.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.IconButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRailItem
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.remio.android.MainViewModel
import cz.remio.android.R
import cz.remio.android.auth.Auth
import kotlinx.coroutines.launch

@Composable
fun RemioApp(vm: MainViewModel = hiltViewModel()) {
    val auth by vm.auth.collectAsStateWithLifecycle()
    CrashReport()
    when (val a = auth) {
        Auth.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        is Auth.LoggedOut -> LoginScreen(vm, a)
        is Auth.LoggedIn -> MainNav(vm)
    }
}

/** Destinations are strings ("home", "smart:today", "list:<id>", "task:<id>") so the back stack survives rotation without custom savers. */
@Composable
private fun MainNav(vm: MainViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val ui = remember { ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
    var stack by rememberSaveable { mutableStateOf(if (ui.getBoolean("onboarded", false)) "home" else "home|reminders:onboarding") }
    val dests = stack.split("|")
    val layout = layoutFor(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)
    val cvm: cz.remio.android.CalendarViewModel = hiltViewModel()
    // the global search lies over everything (D-111): where it was opened from, and whether its scope starts there
    var search by rememberSaveable { mutableStateOf<String?>(null) }
    var searchHere by rememberSaveable { mutableStateOf(false) }
    var openCollection by remember { mutableStateOf<String?>(null) }
    fun place(): String {
        val top = stack.split("|").last()
        val calendar = if (layout == Layout.COMPACT) kindOf(top) == "calendar" || kindOf(top) == "event" else Nav.calTop(stack) != null
        if (calendar) return "calendar:"
        if (stack.split("|").any { kindOf(it) == "notes" } && kindOf(top) == "notes") return openCollection?.let { "notes:$it" }.orEmpty()
        val view = if (kindOf(top) == "list" || kindOf(top) == "task") stack.split("|").lastOrNull { kindOf(it) == "list" } else null
        return view.orEmpty()
    }
    fun openSearch(here: Boolean) { searchHere = here; search = place() }
    fun go(d: String) { if (kindOf(d) == "search") openSearch(here = true) else stack = Nav.open(stack, d, layout) }
    /** Switching modules starts that module afresh (tasks are the root). */
    fun module(m: Module) { stack = when (m) { Module.TASKS -> "home"; Module.NOTES -> "home|notes:"; Module.CALENDAR -> "home|calendar:" } }
    fun back() { stack = Nav.back(stack, layout) }
    fun top(i: Int) { if (TOP[i] == "search") openSearch(here = false) else stack = if (i == 0) "home" else "home|${TOP[i]}" }
    LaunchedEffect(layout) { SearchShortcut.presses.collect { if (search != null) search = null else openSearch(here = false) } }
    BackHandler(dests.size > 1 && layout != Layout.COMPACT) { back() }
    val backProgress = remember { androidx.compose.animation.core.Animatable(0f) }
    var peek by remember { mutableStateOf(false) }
    var backFromRight by remember { mutableStateOf(false) }
    var skipTransition by remember { mutableStateOf(false) } // the drag already animated the pop, the usual slide-out would play it twice
    androidx.activity.compose.PredictiveBackHandler(dests.size > 1 && layout == Layout.COMPACT) { events ->
        peek = true
        try {
            events.collect { e -> backFromRight = e.swipeEdge == androidx.activity.BackEventCompat.EDGE_RIGHT; backProgress.snapTo(e.progress) }
            skipTransition = true
            backProgress.animateTo(1f, androidx.compose.animation.core.tween(Motion.FAST, easing = Motion.EaseOut))
            back()
            backProgress.snapTo(0f)
            peek = false
            androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }
            skipTransition = false
        } catch (c: kotlinx.coroutines.CancellationException) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { backProgress.animateTo(0f, androidx.compose.animation.core.tween(Motion.BASE, easing = Motion.EaseOut)) }
            peek = false
            throw c
        }
    }
    LaunchedEffect(Unit) { vm.sync() }
    LaunchedEffect(Unit) { runCatching { cz.remio.android.push.Push.register(ctx) } } // a failure just means the background sync covers this device
    // live sync while the app is visible: a hint from the server pulls at once (the server also covers other devices)
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.liveSync() } }

    val motionOn = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undoLabel = stringResource(R.string.undo)
    /** Message with Undo: forgiveness instead of a confirmation (D-042). */
    val notify: (String, () -> Unit) -> Unit = { msg, undo ->
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            if (snack.showSnackbar(msg, undoLabel, duration = androidx.compose.material3.SnackbarDuration.Long) == SnackbarResult.ActionPerformed) undo()
        }
    }

    val toast by vm.toast.collectAsStateWithLifecycle()
    toast?.let { msg -> val text = stringResource(msg); LaunchedEffect(msg) { snack.showSnackbar(text); vm.toast.value = null } }

    val labels = listOf(R.string.lists, R.string.today, R.string.search, R.string.settings)
    val icons = listOf(ic.list, ic.cal, R.drawable.ic_search, R.drawable.ic_adjustments)
    val current = topIndex(dests.last())
    // while the back gesture is dragged, the bar of the screen underneath is already shown, so nothing resizes at the end
    val barDest = if (peek) Nav.back(stack).split("|").last() else dests.last()
    val showBar = layout == Layout.COMPACT && topIndex(barDest) >= 0
    // rail layouts: the lists slide out over the panes (below LARGE) and the only "new task" button sits in the rail (D-053)
    var drawer by rememberSaveable { mutableStateOf(false) }
    var newTask by rememberSaveable { mutableStateOf(false) }
    // what the rail asked of the notes; they take it even when they open for it (from the settings)
    var newNote by rememberSaveable { mutableStateOf(false) }
    var notesGo by remember { mutableStateOf<String?>(null) }
    var notesPage by remember { mutableStateOf("tree") }
    val drawerOpen = drawer && (layout == Layout.MEDIUM || layout == Layout.EXPANDED)
    BackHandler(drawerOpen) { drawer = false }
    val overlayShown = layout != Layout.COMPACT && Nav.panes(stack).overlay?.let { kindOf(it) in setOf("trash", "share", "reminders", "tags", "notes", "account", "set", "notepage") } == true

    androidx.compose.runtime.CompositionLocalProvider(LocalMotionOn provides motionOn) {
    Scaffold(
        snackbarHost = { SnackbarHost(snack) }, contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        bottomBar = {
            // keyed by module: another module brings its own bar at once, only screens within a module slide it
            androidx.compose.runtime.key(moduleOf(barDest)) {
                androidx.compose.animation.AnimatedVisibility(
                    showBar,
                    enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(Motion.BASE, easing = Motion.EaseOut)) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Motion.BASE)),
                    exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(Motion.FAST, easing = Motion.EaseOut)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(Motion.FAST)),
                ) {
                    androidx.compose.material3.NavigationBar {
                        labels.forEachIndexed { i, l -> NavigationBarItem(current == i, { top(i) }, icon = { Ic(icons[i]) }, label = { Text(stringResource(l)) }) }
                    }
                }
            }
        },
    ) { pad ->
        Row(Modifier.fillMaxSize().padding(pad)) {
            if (layout != Layout.COMPACT) {
                val panes = Nav.panes(stack)
                val module = Nav.module(stack)
                val settingsPanes = Nav.settings(stack)
                val inSettings = settingsPanes != null
                val sel = if (inSettings) 3 else if (panes.view == "smart:today") 1 else 0
                // the destinations sit in the middle of the whole rail: the space under them also counts the header's height
                var railHeader by remember { mutableStateOf(0) }
                androidx.compose.material3.NavigationRail(
                    Modifier.fillMaxHeight(),
                    header = {
                        Column(Modifier.onSizeChanged { railHeader = it.height }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            // module switcher above "new": the badge of the current module opens tasks and notes
                            var modules by remember { mutableStateOf(false) }
                            val mod = when (module) { "calendar" -> Module.CALENDAR; "notes" -> Module.NOTES; else -> Module.TASKS }
                            Box {
                                Column(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).clickable { modules = true }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    ModuleBadge(mod, 40.dp); Ic(ic.chevronDown, size = 14.dp, tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                ModuleMenu(modules, { modules = false }) {
                                    ModuleItems(mod) { modules = false; drawer = false; if (it != mod) module(it) }
                                }
                            }
                            androidx.compose.material3.FloatingActionButton(
                                {
                                    drawer = false
                                    when (mod) {
                                        Module.CALENDAR -> { if (Nav.calTop(stack) == null) stack = "home|calendar:"; go("eventnew:") }
                                        Module.NOTES -> { if (inSettings) stack = "home|notes:"; newNote = true }
                                        else -> newTask = true
                                    }
                                },
                                containerColor = if (mod == Module.CALENDAR) androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer else mod.color,
                                contentColor = if (mod == Module.CALENDAR) androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer else androidx.compose.ui.graphics.Color.White,
                            ) {
                                Ic(ic.plus, description = stringResource(when (mod) { Module.CALENDAR -> R.string.cal_new_event; Module.NOTES -> R.string.notes_new_note; else -> R.string.new_task }))
                            }
                        }
                    },
                ) {
                    // centred on the whole rail (the header's height counted), never pushed up into the header when space is short
                    val railCenter = Alignment { size, space, _ ->
                        androidx.compose.ui.unit.IntOffset((space.width - size.width) / 2, ((space.height - size.height) / 2 - railHeader / 2).coerceAtLeast(0))
                    }
                    Box(Modifier.weight(1f), contentAlignment = railCenter) { Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val settingsItem: @Composable () -> Unit = {
                        NavigationRailItem(inSettings, { drawer = false; CalPanel.open.value = false; go("settings:") }, icon = { Ic(icons[3]) }, label = { Text(stringResource(labels[3]), maxLines = 1) })
                    }
                    if (module == "calendar") {
                        // calendar, bookings and free time; the views are switched inside the calendar (D-099)
                        val section by cvm.section.collectAsStateWithLifecycle()
                        val pending by cvm.bookingPending.collectAsStateWithLifecycle()
                        for ((sec, icon, label) in SECTIONS) NavigationRailItem(!inSettings && section == sec, { CalPanel.open.value = false; cvm.section.value = sec; stack = "home|calendar:" }, icon = { SectionIcon(sec, icon, pending) }, label = { Text(stringResource(label), maxLines = 1) })
                        settingsItem()
                    } else if (module == "notes") {
                        // the tabs of the notes live here (one menu): collections, search, trash, properties, then the app settings
                        val tabs = listOf(Triple("tree", ic.folder, R.string.notes_collections), Triple("search", ic.search, R.string.search), Triple("trash", ic.trash, R.string.trash), Triple("props", ic.tag, R.string.notes_prop_settings))
                        for ((name, icon, label) in tabs) NavigationRailItem(!inSettings && notesPage == name, { drawer = false; if (name == "search") openSearch(here = false) else { if (Nav.panes(stack).overlay?.let(::kindOf) != "notes") stack = "home|notes:"; notesGo = name } }, icon = { Ic(icon) }, label = { Text(stringResource(label), maxLines = 1) })
                        settingsItem()
                    } else listOf(0, 1, 2, 3).forEach { i ->
                        NavigationRailItem(if (drawerOpen) i == 0 else sel == i, {
                            if (i == 0 && layout != Layout.LARGE) drawer = !drawer
                            else { drawer = false; if (i == 0) stack = "home" else top(i) }
                        }, icon = { Ic(icons[i]) }, label = { Text(stringResource(labels[i])) })
                    }
                    } }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight().then(if (showBar) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) {
                val d = dests.last()
                if (layout == Layout.COMPACT) {
                    val bg = androidx.compose.material3.MaterialTheme.colorScheme
                    val screen: @Composable (String) -> Unit = { dd ->
                        val kind = kindOf(dd)
                        val arg = dd.substringAfter(":", "")
                        // opaque, so the screen below does not shine through while two screens overlap
                        Box(Modifier.fillMaxSize().background(bg.background)) { when (kind) {
                            "home" -> HomeScreen(vm, onOpen = ::go)
                            "settings" -> SettingsScreen(vm, onOpen = ::go, cvm)
                            "set" -> SettingsPage(arg, vm, cvm, ::go, ::back)
                            "notepage" -> NotesScreen(vm, only = arg, onBack = ::back, bar = false)
                            "trash" -> TrashScreen(vm, onBack = ::back)
                            "account" -> AccountScreen(vm, onBack = ::back)
                            "notes" -> NotesScreen(vm, arg, onBack = ::back, onOpenTask = { go("task:$it") }, onSettings = { go("settings:") }, onCalendar = { module(Module.CALENDAR) }, onSearch = ::openSearch, onCollection = { openCollection = it })
                            "calendar" -> CalendarScreen(vm, onOpen = ::go, onModule = ::module, onSearch = { go("search:") }, onSettings = { go("settings:") }, notify = notify)
                            "event" -> EventDetailScreen(arg, onBack = ::back, onOpen = ::go, notify = notify)
                            "eventedit", "eventnew" -> EventEditScreen(kind == "eventnew", arg, onDone = ::back)
                            "tags" -> TagsScreen(vm, onBack = ::back, notify = notify)
                            "share" -> ShareScreen(vm, arg, onBack = ::back)
                            "reminders" -> RemindersScreen(vm, arg == "onboarding") { ui.edit().putBoolean("onboarded", true).apply(); back() }
                            "task", "caltask" -> DetailScreen(vm, arg, onBack = ::back, notify = notify, onOpen = ::go)
                            "calshare" -> CalShareScreen(arg, onBack = ::back)
                            else -> TasksScreen(vm, kind, arg, onBack = ::back, onOpen = ::go, notify = notify)
                        } }
                    }
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    // predictive back (like the system settings): the screen shrinks into a rounded card and the previous one shows underneath
                    Box(Modifier.fillMaxSize().background(bg.surfaceContainerHigh)) {
                        if (peek) Box(Modifier.fillMaxSize().graphicsLayer { val sc = 0.94f + 0.06f * backProgress.value; scaleX = sc; scaleY = sc }) {
                            screen(Nav.back(stack).split("|").last())
                        }
                        Box(
                            Modifier.fillMaxSize().graphicsLayer {
                                val p = backProgress.value
                                val sc = 1f - 0.1f * p
                                scaleX = sc; scaleY = sc
                                translationX = (if (backFromRight) -1f else 1f) * p * with(density) { 24.dp.toPx() }
                                alpha = if (p > 0.6f) 1f - (p - 0.6f) / 0.4f else 1f
                                if (p > 0f) { shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp); clip = true }
                            },
                        ) {
                            androidx.compose.animation.AnimatedContent(
                                d, Modifier.fillMaxSize(), transitionSpec = { screenTransition(initialState, targetState, motionOn && !skipTransition) }, label = "screen",
                            ) { dd -> screen(dd) }
                        }
                    }
                } else {
                    val panes = Nav.panes(stack)
                    val calTop = Nav.calTop(stack)
                    val settings = Nav.settings(stack)
                    if (settings != null) SettingsWide(vm, cvm, settings.category, ::go) {
                        val page = settings.page
                        // a category has the list beside it, so only the pages below one carry a back arrow
                        val up: (() -> Unit)? = if (page == settings.category) null else ::back
                        androidx.compose.runtime.key(page) { when (kindOf(page)) {
                            "account" -> AccountScreen(vm, onBack = up)
                            "tags" -> TagsScreen(vm, onBack = ::back, notify = notify)
                            "trash" -> TrashScreen(vm, onBack = ::back)
                            "reminders" -> RemindersScreen(vm, false, ::back)
                            "notepage" -> NotesScreen(vm, only = page.substringAfter(":"), onBack = ::back, bar = false)
                            else -> SettingsPage(page.substringAfter(":"), vm, cvm, ::go, up)
                        } }
                    }
                    else if (calTop != null) CalendarWide(vm, calTop, ::go, ::back, ::module, { go("search:") }, { go("settings:") }, notify)
                    else when (panes.overlay?.let(::kindOf)) {
                        "trash" -> TrashScreen(vm, onBack = ::back)
                        "account" -> AccountScreen(vm, onBack = ::back)
                        "set" -> SettingsPage(panes.overlay!!.substringAfter(":"), vm, cvm, ::go, ::back)
                        // keyed: a note picked in the search opens even when the notes are already on screen
                        "notes" -> androidx.compose.runtime.key(panes.overlay) { NotesScreen(vm, panes.overlay!!.substringAfter(":"), onBack = ::back, onOpenTask = { go("task:$it") }, newNote = newNote, onNewNote = { newNote = false }, go = notesGo, onGo = { notesGo = null }, bar = false, onPage = { notesPage = it }, onSearch = ::openSearch, onCollection = { openCollection = it }) }
                        "tags" -> TagsScreen(vm, onBack = ::back, notify = notify)
                        "share" -> ShareScreen(vm, panes.overlay!!.substringAfter(":"), onBack = ::back)
                        "reminders" -> RemindersScreen(vm, panes.overlay!!.substringAfter(":") == "onboarding") { ui.edit().putBoolean("onboarded", true).apply(); back() }
                        else -> WidePanes(vm, layout, panes, ::go, { stack = "home" }, { stack = Nav.back(stack) }, notify)
                    }
                    ListsDrawer(vm, drawerOpen, onClose = { drawer = false }, onOpen = { drawer = false; go(it) })
                }
            }
        }
    }
    }
    search?.let { from ->
        GlobalSearch(
            vm, from, searchHere,
            SearchTargets(
                task = { listId, id -> stack = "home|list:$listId|task:$id" },
                event = { date, id -> cvm.day.value = date; cvm.tab.value = cz.remio.android.CalTab.DAY; cvm.section.value = cz.remio.android.CalSection.CALENDAR; stack = "home|calendar:|event:$id@" },
                note = { stack = "home|notes:$it" },
            ),
            onClose = { search = null },
        )
    }
    SeriesDialog(cvm) // the series question of the calendar, wherever it was asked from
    val data by vm.data.collectAsStateWithLifecycle()
    val d = data
    if (newTask && layout != Layout.COMPACT && d != null) {
        QuickAddSheet(vm, d, defaultListId = Nav.panes(stack).view.takeIf { kindOf(it) == "list" }?.substringAfter(":"), onDismiss = { newTask = false })
    }
}

/** The lists sliding out from the rail over the panes. */
@Composable
private fun ListsDrawer(vm: MainViewModel, open: Boolean, onClose: () -> Unit, onOpen: (String) -> Unit) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    Scrim(open, onClose)
    androidx.compose.animation.AnimatedVisibility(
        open,
        enter = androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(Motion.SLOW, easing = Motion.EaseOut)) { -it },
        exit = androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(Motion.BASE, easing = Motion.EaseOut)) { -it },
    ) {
        androidx.compose.material3.Surface(
            Modifier.width(340.dp).fillMaxHeight(), color = scheme.surfaceContainerLow, shadowElevation = 8.dp,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
        ) { HomeScreen(vm, onOpen = onOpen, rail = true) }
    }
}

@Composable
private fun Scrim(visible: Boolean, onClick: () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(visible, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
        Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.scrim.copy(alpha = .32f)).clickable(onClickLabel = stringResource(R.string.close), onClick = onClick))
    }
}

/** Task list and detail of the rail layouts (D-053); a large tablet also keeps the lists on the left. */
@Composable
private fun WidePanes(vm: MainViewModel, layout: Layout, panes: Nav.Panes, onOpen: (String) -> Unit, onViewGone: () -> Unit, onCloseTask: () -> Unit, notify: (String, () -> Unit) -> Unit) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    val kind = kindOf(panes.view)
    val arg = panes.view.substringAfter(":", "")
    val tasks: @Composable () -> Unit = { TasksScreen(vm, kind, arg, onBack = onViewGone, onOpen = onOpen, notify = notify, rail = true) }
    Row(Modifier.fillMaxSize()) {
        if (layout == Layout.LARGE) {
            Box(Modifier.width(300.dp)) { HomeScreen(vm, onOpen = onOpen, rail = true) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(scheme.outlineVariant))
        }
        ResizablePanes(
            "tasks", panes.task != null, { total -> if (layout == Layout.MEDIUM) 340f else total - 400f }, onCloseTask,
            Modifier.weight(1f), main = tasks,
        ) { panes.task?.let { DetailScreen(vm, it, onBack = onCloseTask, notify = notify, onOpen = onOpen) } }
    }
}

/** After a crash the next start shows what went wrong, ready to copy into a bug report. */
@Composable
private fun CrashReport() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var text by remember { mutableStateOf(cz.remio.android.CrashLog.last(ctx)) }
    val shown = text ?: return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { cz.remio.android.CrashLog.clear(ctx); text = null },
        title = { Text(stringResource(R.string.crash_title)) },
        text = {
            Column {
                Text(stringResource(R.string.crash_text), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(shown, Modifier.padding(top = 8.dp).height(220.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), style = androidx.compose.material3.MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({
                val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("remio crash", shown))
            }) { Text(stringResource(R.string.crash_copy)) }
        },
        dismissButton = { androidx.compose.material3.TextButton({ cz.remio.android.CrashLog.clear(ctx); text = null }) { Text(stringResource(R.string.close)) } },
    )
}
