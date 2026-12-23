package cz.remio.android.ui

import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.remio.android.CalData
import cz.remio.android.R
import cz.remio.core.calendar.Occ
import cz.remio.core.calendar.TaskOcc
import cz.remio.core.calendar.daysOf
import cz.remio.core.calendar.layoutDay
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private const val PAGES = 20_000
private const val MID = PAGES / 2
private val EPOCH: LocalDate = LocalDate.of(2000, 1, 1)

/** What the calendar does with a task of the layer (D-094): the circle completes it, the row opens it. */
class TaskHooks(val open: (cz.remio.core.model.Task) -> Unit, val toggle: (cz.remio.core.model.Task) -> Unit)

/** "10:30" in the device's time format. */
fun taskTime(hhmm: String): String = hm(hhmm.take(2).toInt() * 60 + hhmm.substring(3, 5).toInt())

/** A task row's colour: its list's, the calendar's accent otherwise. */
@Composable
fun taskColor(t: TaskOcc): Color = parseColor(t.color, MaterialTheme.colorScheme.primary)

/** What the screen reads for an occurrence row: title, or "Busy" for one seen only as busy time (D-091). */
@Composable
fun occTitle(o: Occ): String = when {
    o.ev.busy -> stringResource(R.string.cal_busy)
    o.ev.title.isBlank() -> stringResource(R.string.cal_untitled)
    else -> o.ev.title
}

/** A day of the agenda and the rows in it: events, then the day's tasks. */
private data class AgendaDay(val day: LocalDate, val occ: List<Occ>, val tasks: List<TaskOcc>)

/** Agenda (D-099): days from the chosen one on, each day's rows in one rounded card. [today] counts the presses of Today. */
@Composable
fun CalAgenda(d: CalData, selected: LocalDate, today: Int, onOpen: (Occ) -> Unit, tasks: TaskHooks) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var span by remember(selected) { mutableStateOf(60L) }
    val occ by rememberOccurrences(d, selected, selected.plusDays(span))
    val layer = remember(d, selected, span) { d.taskLayer(selected, selected.plusDays(span)) }
    val days = remember(occ, layer) {
        val map = sortedMapOf<LocalDate, MutableList<Occ>>()
        for (o in occ) {
            val (a, b) = daysOf(o)
            var x = maxOf(LocalDate.parse(a), selected)
            while (!x.isAfter(LocalDate.parse(b))) { map.getOrPut(x) { mutableListOf() } += o; x = x.plusDays(1) }
        }
        val byDay = layer.groupBy { LocalDate.parse(it.date) }
        (map.keys + byDay.keys).toSortedSet().map { k -> AgendaDay(k, map[k].orEmpty().sortedWith(compareBy<Occ> { !it.allDay }.thenBy { it.startMs }), byDay[k].orEmpty()) }
    }
    val state = rememberLazyListState()
    LaunchedEffect(today) { if (today > 0) state.scrollToItem(0) }
    LaunchedEffect(state, span) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last -> if (last >= state.layoutInfo.totalItemsCount - 3 && span < 730) span += 60 }
    }
    val now = LocalDate.now()
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 96.dp)) {
        // events arrive after the tasks: without a fixed first item the list would anchor below them
        item(key = "top") { Spacer(Modifier.height(1.dp)) }
        if (days.isEmpty()) item(key = "empty") {
            Text(stringResource(R.string.cal_no_events), Modifier.fillMaxWidth().padding(32.dp), color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        for (day in days) {
            item(key = "h${day.day}") {
                Text(dayHeader(ctx, day.day, now), Modifier.padding(start = 24.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge,
                    color = if (day.day == now) CalendarColor else scheme.onSurfaceVariant)
            }
            item(key = "c${day.day}") {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainerLow)) {
                    day.occ.forEachIndexed { i, o ->
                        if (i > 0) GrpDivider()
                        AgendaRow(o, day.day, onOpen)
                    }
                    day.tasks.forEachIndexed { i, t ->
                        if (i > 0 || day.occ.isNotEmpty()) GrpDivider()
                        TaskRow(t, tasks)
                    }
                }
            }
        }
    }
}

private val TIME = 48.dp

@Composable
private fun AgendaRow(o: Occ, day: LocalDate, onOpen: (Occ) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val c = calColor(o.ev.color ?: o.cal.color)
    val title = occTitle(o)
    val ctx = LocalContext.current
    val first = !o.allDay && localDateOf(o.startMs) == day
    val last = !o.allDay && localDateOf(maxOf(o.startMs, o.endMs - 1)) == day
    val desc = "$title, ${o.cal.name}, ${occWhen(ctx, o)}"
    val join = if (o.ev.busy) null else safeWebUri(o.ev.conferenceUrl)
    Row(Modifier.fillMaxWidth().clickable { onOpen(o) }, verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 60.dp).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp).semantics(mergeDescendants = true) { contentDescription = desc },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.widthIn(min = TIME), horizontalAlignment = Alignment.End) {
                if (o.allDay || (!first && !last)) Text(stringResource(R.string.cal_all_day_short), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, modifier = Modifier.width(TIME))
                else {
                    Text(if (first) hm(o.startMs) else "…", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    Text(if (last) hm(o.endMs) else "…", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
            }
            Box(Modifier.padding(horizontal = 10.dp).width(4.dp).height(36.dp).clip(RoundedCornerShape(2.dp)).background(c))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontStyle = if (o.ev.status == "tentative") FontStyle.Italic else null)
                val sub = o.ev.location?.takeIf { it.isNotBlank() && !o.ev.busy } ?: if (o.allDay && o.end > cz.remio.core.calendar.addDays(o.start, 1)) stringResource(R.string.cal_until, shortDate(LocalDate.parse(cz.remio.core.calendar.addDays(o.end, -1)))) else null
                if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val t = scheme.onSurfaceVariant
                if (o.recurring) Ic(ic.repeat, size = 16.dp, tint = t)
                if (o.ev.private) Ic(R.drawable.ic_lock, size = 16.dp, tint = t)
            }
        }
        if (join != null) FilledTonalButton({ openUri(ctx, join) }, Modifier.padding(end = 12.dp).height(36.dp), contentPadding = PaddingValues(horizontal = 14.dp)) {
            Ic(R.drawable.ic_video, size = 18.dp); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.cal_join))
        }
    }
}

/** A task of the layer in the agenda: the circle completes it, the row opens it; a completed one stays struck through. */
@Composable
private fun TaskRow(t: TaskOcc, hooks: TaskHooks) {
    val scheme = MaterialTheme.colorScheme
    val done = t.task.completedAt != null
    val title = t.task.title.ifBlank { stringResource(R.string.cal_untitled) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClickLabel = stringResource(R.string.open)) { hooks.open(t.task) }.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.widthIn(min = TIME), horizontalAlignment = Alignment.End) {
            Text(t.time?.let(::taskTime) ?: stringResource(R.string.cal_all_day_short), style = if (t.time == null) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                fontWeight = if (t.time == null) null else FontWeight.Bold, textAlign = TextAlign.End, modifier = if (t.time == null) Modifier.width(TIME) else Modifier, maxLines = 2)
        }
        Box(Modifier.padding(start = 8.dp).width(24.dp), contentAlignment = Alignment.Center) { Box(Modifier.requiredSize(48.dp), contentAlignment = Alignment.Center) { CheckCircle(done, taskColor(t)) { hooks.toggle(t.task) } } }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textDecoration = if (done) TextDecoration.LineThrough else null, color = if (done) scheme.onSurfaceVariant else scheme.onSurface)
            Text(stringResource(R.string.cal_task_in, t.listName), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val HOUR = 52.dp

/** The hour labels need more room with a.m. and p.m. */
@Composable
private fun gutter(): Dp = if (android.text.format.DateFormat.is24HourFormat(LocalContext.current)) 44.dp else 58.dp

private fun weekStart(d: LocalDate): LocalDate = d.minusDays(((d.dayOfWeek.value - firstDayOfWeek() + 7) % 7).toLong())

/** A row of the grid: an event, or a task with a time shown as a narrow row (D-094). */
private sealed interface DayItem { val startMs: Long; val endMs: Long }
private class EvItem(val o: Occ) : DayItem { override val startMs get() = o.startMs; override val endMs get() = o.endMs }
private class TkItem(val t: TaskOcc) : DayItem { override val startMs get() = t.startMs; override val endMs get() = t.endMs }

/** Callbacks and state of the hour grid. */
class GridHooks(
    val open: (Occ) -> Unit, val new: (LocalDate, Int) -> Unit, val tasks: TaskHooks, val move: (Occ, Long) -> Boolean,
    /** The destination of the event open beside the grid, filled with its colour. */
    val selected: String? = null,
    /** The new event being named in the quick sheet, drawn dashed: day and minutes. */
    val draft: Pair<LocalDate, Int>? = null,
)

/** Day view (D-099): the week on top, the chosen day below; the day follows the finger and settles on release (D-102). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalDay(d: CalData, selected: LocalDate, onSelect: (LocalDate) -> Unit, hooks: GridHooks) {
    val pager = rememberPagerState(MID + ChronoUnit.DAYS.between(LocalDate.now(), selected).toInt()) { PAGES }
    fun dayOf(page: Int) = LocalDate.now().plusDays((page - MID).toLong())
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { p -> if (dayOf(p) != selected) onSelect(dayOf(p)) } }
    LaunchedEffect(selected) { val p = MID + ChronoUnit.DAYS.between(LocalDate.now(), selected).toInt(); if (p != pager.currentPage) pager.scrollToPage(p) } // a tap jumps without animation
    Column(Modifier.fillMaxSize()) {
        WeekHeader(weekStart(selected), selected, onSelect)
        HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1, key = { it }) { page -> TimeGrid(d, listOf(dayOf(page)), hooks) }
    }
}

/** Week view: seven columns, a week per page; a day in the header opens that day. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalWeek(d: CalData, selected: LocalDate, onSelect: (LocalDate) -> Unit, onOpenDay: (LocalDate) -> Unit, hooks: GridHooks) {
    val base = weekStart(LocalDate.now())
    fun pageOf(day: LocalDate) = MID + ChronoUnit.WEEKS.between(base, weekStart(day)).toInt()
    fun startOf(page: Int) = base.plusWeeks((page - MID).toLong())
    val pager = rememberPagerState(pageOf(selected)) { PAGES }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { p -> if (pageOf(selected) != p) onSelect(startOf(p)) } }
    LaunchedEffect(selected) { val p = pageOf(selected); if (p != pager.currentPage) pager.scrollToPage(p) }
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page ->
        val start = startOf(page)
        Column(Modifier.fillMaxSize()) {
            WeekHeader(start, null, onOpenDay)
            TimeGrid(d, List(7) { start.plusDays(it.toLong()) }, hooks)
        }
    }
}

/** Weekday and number of seven days; the circle marks [selected], without one it marks today. */
@Composable
private fun WeekHeader(start: LocalDate, selected: LocalDate?, onPick: (LocalDate) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val today = LocalDate.now()
    Row(Modifier.fillMaxWidth().padding(start = gutter(), end = 4.dp)) {
        for (i in 0 until 7) {
            val day = start.plusDays(i.toLong())
            val circle = day == (selected ?: today)
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onPick(day) }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(weekdayShort(day).lowercase(), style = MaterialTheme.typography.labelMedium, color = if (day == today) CalendarColor else scheme.onSurfaceVariant, maxLines = 1)
                Box(Modifier.size(34.dp).clip(CircleShape).then(if (circle) Modifier.background(CalendarColor) else Modifier), contentAlignment = Alignment.Center) {
                    Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium, color = if (circle) Color.White else if (day == today) CalendarColor else scheme.onSurface)
                }
            }
        }
    }
}

/** The all-day lane and the hours of one or seven days. */
@Composable
private fun TimeGrid(d: CalData, days: List<LocalDate>, hooks: GridHooks) {
    val scheme = MaterialTheme.colorScheme
    val from = days.first(); val to = days.last().plusDays(1)
    val occ by rememberOccurrences(d, from, to)
    val layer = remember(d, from, to) { d.taskLayer(from, to) }
    val narrow = days.size > 1
    val left = gutter()
    val density = LocalDensity.current
    val scroll = rememberScrollState(with(density) { (HOUR * 8 - 8.dp).roundToPx() })
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = System.currentTimeMillis() } } // moves once a minute, no transition (D-102)
    // the draft must stay above the quick sheet
    LaunchedEffect(hooks.draft) { hooks.draft?.takeIf { it.first in days }?.let { scroll.animateScrollTo(with(density) { (HOUR * (it.second / 60f) - 12.dp).roundToPx().coerceAtLeast(0) }) } }
    val allDay = days.map { day ->
        val key = day.toString()
        occ.filter { o -> o.allDay && daysOf(o).let { (a, b) -> key >= a && key <= b } } to layer.filter { it.time == null && it.date == key }
    }
    Column(Modifier.fillMaxSize().clipToBounds()) {
        if (allDay.any { it.first.isNotEmpty() || it.second.isNotEmpty() }) Row(Modifier.fillMaxWidth().padding(end = 4.dp, top = 2.dp, bottom = 4.dp).heightIn(max = 112.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.cal_all_day_short), Modifier.width(left).padding(end = 4.dp, top = 4.dp), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.End, maxLines = 2)
            for ((events, dayTasks) in allDay) Column(Modifier.weight(1f).padding(horizontal = 1.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (o in events) {
                    val c = calColor(o.ev.color ?: o.cal.color)
                    val on = hooks.selected == eventDest(o)
                    Text(occTitle(o), Modifier.fillMaxWidth().heightIn(min = if (narrow) 24.dp else 32.dp).clip(RoundedCornerShape(6.dp)).background(if (on) c else androidx.compose.ui.graphics.lerp(scheme.surface, c, .18f))
                        .clickable { hooks.open(o) }.padding(horizontal = if (narrow) 3.dp else 8.dp, vertical = if (narrow) 4.dp else 6.dp),
                        style = if (narrow) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (on) Color.White else scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                for (t in dayTasks) if (narrow) SmallTask(t, hooks.tasks, Modifier.fillMaxWidth().heightIn(min = 24.dp)) else TaskChip(t, hooks.tasks, Modifier.fillMaxWidth().heightIn(min = 32.dp))
            }
        }
        HorizontalDivider(color = scheme.outlineVariant)
        BoxWithConstraints(Modifier.fillMaxSize().verticalScroll(scroll)) {
            val dayW = (maxWidth - left - 4.dp) / days.size
            Box(Modifier.fillMaxWidth().height(HOUR * 24).pointerInput(days) {
                detectTapGestures(onLongPress = { p ->
                    if (p.x < left.toPx()) return@detectTapGestures
                    val col = ((p.x - left.toPx()) / dayW.toPx()).toInt().coerceIn(0, days.lastIndex)
                    val min = ((p.y / HOUR.toPx()) * 60).toInt() / 15 * 15 // snaps to 15 minutes
                    hooks.new(days[col], min.coerceIn(0, 23 * 60 + 45))
                })
            }) {
                val line = scheme.outlineVariant.copy(alpha = .6f)
                for (h in 0 until 24) {
                    Box(Modifier.offset(x = left, y = HOUR * h).width(dayW * days.size).height(1.dp).background(line))
                    if (h > 0) Text(hm(h * 60), Modifier.offset(y = HOUR * h - 8.dp).width(left - 4.dp), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.End)
                }
                for (i in days.indices) Box(Modifier.offset(x = left + dayW * i).width(1.dp).fillMaxHeight().background(line))
                days.forEachIndexed { i, day ->
                    val dayStart = startOfDayMs(day); val dayEnd = startOfDayMs(day.plusDays(1))
                    val key = day.toString()
                    val items: List<DayItem> = occ.filter { !it.allDay && it.startMs < dayEnd && maxOf(it.endMs, it.startMs + 1) > dayStart }.map(::EvItem) +
                        layer.filter { it.time != null && it.date == key }.map(::TkItem)
                    for (p in layoutDay(items, { maxOf(it.startMs, dayStart) }, { minOf(it.endMs, dayEnd) })) {
                        val top = HOUR * ((maxOf(p.item.startMs, dayStart) - dayStart) / 3_600_000f)
                        val w = (dayW - 2.dp) / p.cols
                        val x = left + dayW * i + 1.dp + w * p.col
                        when (val item = p.item) {
                            is TkItem -> {
                                val at = Modifier.offset(x = x, y = top).width(w - 1.dp).height(HOUR / 2 - 2.dp)
                                if (narrow) SmallTask(item.t, hooks.tasks, at) else TaskChip(item.t, hooks.tasks, at)
                            }
                            is EvItem -> androidx.compose.runtime.key(item.o.key, day) {
                                val h = maxOf(HOUR * ((minOf(item.endMs, dayEnd) - maxOf(item.startMs, dayStart)) / 3_600_000f), 24.dp)
                                DayEvent(item.o, Modifier.offset(x = x, y = top).width(w - 1.dp).height(h - 2.dp), h, hooks.open, hooks.move, hooks.selected == eventDest(item.o), i, days.size, dayW)
                            }
                        }
                    }
                    if (now in dayStart until dayEnd) {
                        val y = HOUR * ((now - dayStart) / 3_600_000f)
                        Box(Modifier.offset(x = left + dayW * i - 4.dp, y = y - 4.dp).size(9.dp).clip(CircleShape).background(CalendarColor))
                        Box(Modifier.offset(x = left + dayW * i, y = y - 1.dp).width(dayW).height(2.dp).background(CalendarColor))
                    }
                }
                hooks.draft?.let { (day, min) ->
                    val i = days.indexOf(day)
                    if (i >= 0) Draft(min, Modifier.offset(x = left + dayW * i + 1.dp, y = HOUR * (min / 60f)).width(dayW - 3.dp).height(HOUR - 2.dp), d, narrow)
                }
            }
        }
    }
}

/** The event being created: a dashed box in the colour of the calendar it would go to. */
@Composable
private fun Draft(minutes: Int, modifier: Modifier, d: CalData, narrow: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val c = calColor(d.defaultCalendar?.color)
    Column(
        modifier.clip(RoundedCornerShape(6.dp)).background(androidx.compose.ui.graphics.lerp(scheme.surface, c, .18f))
            .drawBehind { drawRoundRect(c, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))), cornerRadius = CornerRadius(6.dp.toPx())) }
            .padding(horizontal = if (narrow) 3.dp else 8.dp, vertical = 3.dp),
    ) {
        Text(stringResource(R.string.cal_new_event), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = if (narrow) 2 else 1)
        if (!narrow) Text("${hm(minutes)}–${hm((minutes + 60) % 1440)}", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
    }
}

/** A task in a week column: its ring and name; completing it is one tap away in the task. */
@Composable
private fun SmallTask(t: TaskOcc, hooks: TaskHooks, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val done = t.task.completedAt != null
    val c = taskColor(t)
    Row(modifier.clip(RoundedCornerShape(6.dp)).border(1.dp, c.copy(alpha = .5f), RoundedCornerShape(6.dp)).clickable(onClickLabel = stringResource(R.string.open)) { hooks.open(t.task) }.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).border(1.dp, c, CircleShape).then(if (done) Modifier.background(c) else Modifier))
        Text(t.task.title.ifBlank { stringResource(R.string.cal_untitled) }, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Clip,
            textDecoration = if (done) TextDecoration.LineThrough else null, color = if (done) scheme.onSurfaceVariant else scheme.onSurface)
    }
}

/** A task in the day view: a small circle completes it, the rest opens it; struck through once done. */
@Composable
private fun TaskChip(t: TaskOcc, hooks: TaskHooks, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val done = t.task.completedAt != null
    val c = taskColor(t)
    val title = t.task.title.ifBlank { stringResource(R.string.cal_untitled) }
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, c.copy(alpha = .5f), RoundedCornerShape(8.dp))
            .clickable(onClickLabel = stringResource(R.string.open)) { hooks.open(t.task) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // the circle keeps a 48 dp target, which may spill past a narrow row
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(48.dp).graphicsLayer { scaleX = .6f; scaleY = .6f }, contentAlignment = Alignment.Center) { CheckCircle(done, c) { hooks.toggle(t.task) } }
        }
        Text(listOfNotNull(t.time?.let(::taskTime), title).joinToString(" "), Modifier.weight(1f).padding(end = 6.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textDecoration = if (done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null, color = if (done) scheme.onSurfaceVariant else scheme.onSurface)
    }
}

/**
 * An event in the day or week grid. A long press lifts it (scale 1.02, a haptic tick), it then follows the finger in
 * 15-minute steps (and whole days in the week) and settles on release; if the move is refused it slides back (D-102). Without motion it only jumps.
 */
@Composable
private fun DayEvent(o: Occ, modifier: Modifier, h: Dp, onOpen: (Occ) -> Unit, onMove: (Occ, Long) -> Boolean, selected: Boolean, column: Int, columns: Int, columnWidth: Dp) {
    val scheme = MaterialTheme.colorScheme
    val motion = LocalMotionOn.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val density = LocalDensity.current
    val stepPx = with(density) { (HOUR / 4).toPx() }
    // a new start (the move arrived through sync) puts the box back in its place
    val dy = remember(o.key, o.startMs) { androidx.compose.animation.core.Animatable(0f) }
    var raw by remember(o.key, o.startMs) { mutableStateOf(0f) }
    var rawX by remember(o.key, o.startMs) { mutableStateOf(0f) }
    var days by remember(o.key, o.startMs) { mutableStateOf(0) }
    val columnPx = with(density) { columnWidth.toPx() }
    var lifted by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (lifted && motion) 1.02f else 1f, androidx.compose.animation.core.tween(if (motion) Motion.FAST else 0, easing = Motion.EaseOut), label = "lift")
    val c = calColor(o.ev.color ?: o.cal.color)
    val title = occTitle(o)
    val steps = Math.round(dy.value / stepPx)
    val shift = steps * 15L + days * 1440L
    val desc = "$title, ${o.cal.name}, ${hm(o.startMs)}–${hm(o.endMs)}"
    Column(
        modifier.zIndex(if (lifted) 1f else 0f)
            .graphicsLayer { translationX = days * columnPx; translationY = dy.value; scaleX = scale; scaleY = scale; shadowElevation = if (lifted) 8.dp.toPx() else 0f; shape = RoundedCornerShape(6.dp); clip = true }
            .background(if (selected) c else androidx.compose.ui.graphics.lerp(scheme.surface, c, if (lifted) .32f else .18f))
            .pointerInput(o.key, o.startMs) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { lifted = true; raw = 0f; rawX = 0f; days = 0; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) },
                    onDrag = { change, amount ->
                        change.consume()
                        raw += amount.y
                        if (columns > 1) {
                            rawX += amount.x
                            val next = Math.round(rawX / columnPx).coerceIn(-column, columns - 1 - column)
                            if (next != days) { days = next; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
                        }
                        val snapped = Math.round(raw / stepPx) * stepPx
                        if (snapped != dy.value) {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            scope.launch { dy.snapTo(snapped) }
                        }
                    },
                    onDragEnd = {
                        lifted = false
                        val by = Math.round(dy.value / stepPx) * 15L + days * 1440L
                        if (by != 0L && !onMove(o, by)) scope.launch {
                            days = 0
                            if (motion) dy.animateTo(0f, androidx.compose.animation.core.tween(Motion.BASE, easing = Motion.EaseInOut)) else dy.snapTo(0f)
                        }
                    },
                    onDragCancel = { lifted = false; days = 0; scope.launch { if (motion) dy.animateTo(0f, androidx.compose.animation.core.tween(Motion.BASE, easing = Motion.EaseInOut)) else dy.snapTo(0f) } },
                )
            }
            .clickable { onOpen(o) }
            .semantics(mergeDescendants = true) { contentDescription = desc },
    ) {
        val on = if (selected) Color.White else scheme.onSurface
        val narrow = columns > 1
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(c))
            Column(Modifier.padding(horizontal = if (narrow) 2.dp else 6.dp, vertical = 2.dp)) {
                val name = if (narrow) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge
                Text(title, style = name, fontWeight = FontWeight.Bold, color = on, maxLines = if (narrow) maxOf(1, (h.value / 16).toInt()) else if (h > 48.dp) 2 else 1, overflow = TextOverflow.Ellipsis)
                // while dragging, the time it would move to
                if ((!narrow && h > 36.dp) || lifted) Text(
                    if (lifted) hm(o.startMs + shift * 60_000)
                    else listOfNotNull(hm(o.startMs), o.ev.location?.takeIf { it.isNotBlank() && !o.ev.busy }).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = if (selected) on else scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Month view: the weeks of a month with the names of what is on. A tap on a day starts a new event at nine, a tap on its number
 * opens the day, a tap on an event or task opens that. Months follow the finger too (D-102).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalMonth(d: CalData, selected: LocalDate, onSelect: (LocalDate) -> Unit, onOpenDay: (LocalDate) -> Unit, hooks: GridHooks) {
    val base = YearMonth.now()
    val pager = rememberPagerState(MID + ChronoUnit.MONTHS.between(base, YearMonth.from(selected)).toInt()) { PAGES }
    fun monthOf(p: Int) = base.plusMonths((p - MID).toLong())
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { p -> if (YearMonth.from(selected) != monthOf(p)) onSelect(monthOf(p).atDay(1)) } }
    LaunchedEffect(selected) { val p = MID + ChronoUnit.MONTHS.between(base, YearMonth.from(selected)).toInt(); if (p != pager.currentPage) pager.scrollToPage(p) }
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page -> MonthGrid(d, monthOf(page), onOpenDay, hooks) }
}

private val DAY_HEAD = 30.dp
private val LINE = 17.dp

@Composable
private fun MonthGrid(d: CalData, month: YearMonth, onOpenDay: (LocalDate) -> Unit, hooks: GridHooks) {
    val scheme = MaterialTheme.colorScheme
    val newLabel = stringResource(R.string.cal_new_event)
    val dayLabel = stringResource(R.string.cal_day)
    val start = weekStart(month.atDay(1))
    val weeks = ((ChronoUnit.DAYS.between(start, month.atEndOfMonth()) + 7) / 7).toInt()
    val occ by rememberOccurrences(d, start, start.plusDays(weeks * 7L))
    val layer = remember(d, start) { d.taskLayer(start, start.plusDays(weeks * 7L)).groupBy { LocalDate.parse(it.date) } }
    val byDay = remember(occ) {
        val m = HashMap<LocalDate, MutableList<Occ>>()
        for (o in occ) { val (a, b) = daysOf(o); var x = LocalDate.parse(a); while (!x.isAfter(LocalDate.parse(b))) { m.getOrPut(x) { mutableListOf() } += o; x = x.plusDays(1) } }
        m
    }
    val today = LocalDate.now()
    val line = scheme.outlineVariant.copy(alpha = .6f)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            for (i in 0 until 7) Text(weekdayShort(start.plusDays(i.toLong())).lowercase(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        for (w in 0 until weeks) {
            HorizontalDivider(color = line)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val lines = ((maxHeight - DAY_HEAD) / LINE).toInt().coerceAtLeast(1)
                Row(Modifier.fillMaxSize()) {
                    for (i in 0 until 7) {
                        val day = start.plusDays((w * 7 + i).toLong())
                        val list = byDay[day].orEmpty().sortedWith(compareBy<Occ> { !it.allDay }.thenBy { it.startMs })
                        val dayTasks = layer[day].orEmpty()
                        val total = list.size + dayTasks.size
                        // the last line says how many more there are
                        val shown = if (total > lines) lines - 1 else total
                        val out = YearMonth.from(day) != month
                        val weekend = day.dayOfWeek == java.time.DayOfWeek.SATURDAY || day.dayOfWeek == java.time.DayOfWeek.SUNDAY
                        Column(Modifier.weight(1f).fillMaxHeight().background(if (weekend) scheme.surfaceContainerLow else scheme.surface).clickable(onClickLabel = newLabel) { hooks.new(day, 9 * 60) }.clipToBounds()) {
                            // the whole strip of the number opens the day: the circle alone is too small to hit
                            Box(Modifier.fillMaxWidth().height(DAY_HEAD).clickable(onClickLabel = dayLabel) { onOpenDay(day) }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(24.dp).clip(CircleShape).then(if (day == today) Modifier.background(CalendarColor) else Modifier), contentAlignment = Alignment.Center) {
                                    Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge, color = when { day == today -> Color.White; out -> scheme.onSurfaceVariant.copy(alpha = .5f); else -> scheme.onSurface })
                                }
                            }
                            for (o in list.take(shown)) {
                                val c = calColor(o.ev.color ?: o.cal.color)
                                Row(Modifier.fillMaxWidth().height(LINE).padding(start = 1.dp, end = 1.dp, bottom = 1.dp).clip(RoundedCornerShape(4.dp)).background(if (o.allDay) androidx.compose.ui.graphics.lerp(scheme.surface, c, .2f) else Color.Transparent).then(if (hooks.selected == eventDest(o)) Modifier.border(1.dp, c, RoundedCornerShape(4.dp)) else Modifier).clickable { hooks.open(o) }, verticalAlignment = Alignment.CenterVertically) {
                                    if (!o.allDay) Box(Modifier.width(2.dp).height(12.dp).background(c))
                                    Text(occTitle(o), Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelSmall, fontWeight = if (o.allDay) FontWeight.Bold else null, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                                }
                            }
                            for (t in dayTasks.take(maxOf(0, shown - list.size))) {
                                val done = t.task.completedAt != null
                                Row(Modifier.fillMaxWidth().height(LINE).clickable { hooks.tasks.open(t.task) }.padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).border(1.dp, taskColor(t), CircleShape).then(if (done) Modifier.background(taskColor(t)) else Modifier))
                                    Text(t.task.title, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                                        textDecoration = if (done) TextDecoration.LineThrough else null, color = scheme.onSurfaceVariant)
                                }
                            }
                            if (total > shown) Text(pluralStringResource(R.plurals.cal_more, total - shown, total - shown), Modifier.fillMaxWidth().clickable { onOpenDay(day) }.padding(start = 3.dp), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        }
                        if (i < 6) Box(Modifier.width(1.dp).fillMaxHeight().background(line))
                    }
                }
            }
        }
    }
}

/** Year view: twelve small months, days with events tinted; a month opens. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalYear(d: CalData, selected: LocalDate, onSelect: (LocalDate) -> Unit, onOpenMonth: (YearMonth) -> Unit) {
    val base = LocalDate.now().year
    val pager = rememberPagerState(MID + selected.year - base) { PAGES }
    fun yearOf(p: Int) = base + p - MID
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { p -> if (selected.year != yearOf(p)) onSelect(selected.withYear(yearOf(p))) } }
    LaunchedEffect(selected.year) { val p = MID + selected.year - base; if (p != pager.currentPage) pager.scrollToPage(p) }
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page -> YearGrid(d, yearOf(page), onOpenMonth) }
}

@Composable
private fun YearGrid(d: CalData, year: Int, onOpenMonth: (YearMonth) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val from = LocalDate.of(year, 1, 1)
    val occ by rememberOccurrences(d, from, from.plusYears(1))
    val counts = remember(occ) {
        val m = HashMap<LocalDate, Int>()
        for (o in occ) { val (a, b) = daysOf(o); var x = maxOf(LocalDate.parse(a), from); val end = LocalDate.parse(b); while (!x.isAfter(end) && x.year == year) { m.merge(x, 1, Int::plus); x = x.plusDays(1) } }
        m
    }
    val today = LocalDate.now()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 96.dp)) {
        for (row in 0 until 4) Row(Modifier.fillMaxWidth()) {
            for (col in 0 until 3) {
                val month = YearMonth.of(year, row * 3 + col + 1)
                val locale = LocalConfiguration.current.locales[0]
                val name = month.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }
                val offset = ((month.atDay(1).dayOfWeek.value - firstDayOfWeek() + 7) % 7)
                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = name) { onOpenMonth(month) }.padding(horizontal = 4.dp, vertical = 8.dp)) {
                    Text(name, Modifier.padding(start = 2.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = if (month == YearMonth.from(today)) CalendarColor else scheme.onSurface, maxLines = 1)
                    for (w in 0 until 6) Row(Modifier.fillMaxWidth()) {
                        for (i in 0 until 7) {
                            val n = w * 7 + i - offset + 1
                            Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                                if (n in 1..month.lengthOfMonth()) {
                                    val day = month.atDay(n)
                                    val count = counts[day] ?: 0
                                    val bg = if (day == today) CalendarColor else if (count > 0) CalendarColor.copy(alpha = if (count > 1) .32f else .15f) else Color.Transparent
                                    Box(Modifier.fillMaxSize().padding(.5.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                                        Text(n.toString(), fontSize = 9.sp, lineHeight = 10.sp, color = if (day == today) Color.White else scheme.onSurface, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
