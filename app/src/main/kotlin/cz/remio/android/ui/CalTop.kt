package cz.remio.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.remio.android.CalSection
import cz.remio.android.CalTab
import cz.remio.android.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Module switcher, the month (or year) shown, today, search and the visible calendars. */
@Composable
fun CalTopBar(tab: CalTab, day: LocalDate, waiting: Boolean, name: String, onModule: (Module) -> Unit, onToday: () -> Unit, onSearch: () -> Unit, onCalendars: () -> Unit, onSettings: () -> Unit, rail: Boolean = false) {
    // beside the chip and four buttons a phone has room only for the short month
    val narrow = LocalConfiguration.current.screenWidthDp < 480
    val locale = LocalConfiguration.current.locales[0]
    val title = when {
        tab == CalTab.YEAR -> day.year.toString()
        narrow -> day.format(DateTimeFormatter.ofPattern("LLL yyyy", locale)).replaceFirstChar { it.titlecase(locale) }
        else -> monthTitle(day)
    }
    // beside a widened detail pane there is no room for the month next to the chip, so it gets its own line
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val squeezed = wide && !rail && maxWidth < 360.dp
        Column {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // with the rail the module switcher and the settings live there, as in tasks and notes
                if (!rail) ModuleChip(Module.CALENDAR, onModule)
                if (squeezed) Spacer(Modifier.weight(1f))
                else Text(title, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onToday, Modifier.size(40.dp)) { Ic(R.drawable.ic_calendar_event, description = stringResource(R.string.today)) }
                IconButton(onSearch, Modifier.size(40.dp)) { Ic(ic.search, description = stringResource(R.string.search)) }
                IconButton(onCalendars, Modifier.size(40.dp)) {
                    // invitations waiting for an answer live in the panel behind this button
                    BadgedBox({ if (waiting) Badge(Modifier.size(8.dp)) }) { Ic(R.drawable.ic_eye, description = stringResource(R.string.cal_calendars)) }
                }
                // the same account button as in tasks and notes
                val settings = stringResource(R.string.settings)
                if (!rail) IconButton(onSettings, Modifier.size(40.dp).semantics { contentDescription = settings }) { Avatar(name.ifBlank { "?" }, 32) }
            }
            if (squeezed) Text(title, Modifier.padding(start = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

private val VIEWS = listOf(CalTab.AGENDA to R.string.cal_agenda, CalTab.DAY to R.string.cal_day, CalTab.WEEK to R.string.cal_week, CalTab.MONTH to R.string.cal_month, CalTab.YEAR to R.string.cal_year)

/** The five views in one segmented row; switching is instant, it happens many times a day. */
@Composable
fun ViewSwitcher(tab: CalTab, onPick: (CalTab) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).fillMaxWidth().height(40.dp).border(1.dp, scheme.outline, shape).clip(shape)) {
        VIEWS.forEachIndexed { i, (t, label) ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(scheme.outline))
            Box(
                Modifier.weight(1f).fillMaxHeight().background(if (t == tab) scheme.secondaryContainer else scheme.surface)
                    .selectable(t == tab, role = Role.Tab) { onPick(t) },
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(label), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) }
        }
    }
}

/** Calendar, bookings (with the number waiting) and free time: the bottom bar and the rail share these. */
val SECTIONS = listOf(
    Triple(CalSection.CALENDAR, R.drawable.ic_calendar, R.string.cal_title),
    Triple(CalSection.BOOKINGS, R.drawable.ic_clock, R.string.bk_title),
    Triple(CalSection.FREE, R.drawable.ic_users, R.string.bk_free_title),
)

@Composable
fun SectionIcon(section: CalSection, icon: Int, pending: Int) {
    BadgedBox({ if (section == CalSection.BOOKINGS && pending > 0) Badge { Text(pending.toString()) } }) { Ic(icon) }
}

@Composable
fun CalBottomBar(section: CalSection, pending: Int, onPick: (CalSection) -> Unit) = NavigationBar {
    for ((s, icon, label) in SECTIONS) NavigationBarItem(section == s, { onPick(s) }, icon = { SectionIcon(s, icon, pending) }, label = { Text(stringResource(label), maxLines = 1) })
}
