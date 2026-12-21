package cz.remio.core

import cz.remio.core.calendar.CalendarT
import cz.remio.core.calendar.DEFAULT_ALARMS
import cz.remio.core.calendar.Role
import cz.remio.core.model.SearchGroup
import cz.remio.core.model.Task
import cz.remio.core.model.recentWith
import cz.remio.core.model.searchEventTimes
import cz.remio.core.model.searchEvents
import cz.remio.core.model.searchGroups
import cz.remio.core.model.searchMarks
import cz.remio.core.model.searchMatches
import cz.remio.core.model.searchTasks
import cz.remio.core.sync.Entities
import cz.remio.core.sync.Field
import cz.remio.core.sync.Rec
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalSearchTest {
    @Test fun everyWordStartsSomeWord() {
        assertTrue(searchMatches("Koupit kávu", "kav"))
        assertTrue(searchMatches("Koupit kávu", "KÁVU koup"))
        assertTrue(searchMatches("e-mail: poslat", "mail pos"))
        assertFalse(searchMatches("Koupit kávu", "oupit")) // not inside a word
        assertFalse(searchMatches("Koupit kávu", "kava čaj"))
        assertFalse(searchMatches("", "a"))
    }

    @Test fun marksTheStartsOfWords() {
        assertEquals(listOf(0..2, 8..10), searchMarks("Kávovar kávový", "kav"))
        assertEquals(listOf(0..1, 2..3), searchMarks("Kávu", "ka kávu")) // overlaps are never marked twice, as on the web
        assertEquals(emptyList<IntRange>(), searchMarks("Koupit kávu", "kava čaj"))
    }

    private fun task(id: String, title: String, list: String = "l", done: Boolean = false, notes: String = "") =
        Task(id, list, title, notes, null, null, false, false, 0, if (done) "2026-01-01T00:00:00Z" else null, "a0", null, false, null, null)

    @Test fun openTasksFirstAtMostSix() {
        val ts = listOf(task("done", "káva", done = true), task("notes", "Porada", notes = "káva a podklady"), task("other", "čaj")) +
            (1..6).map { task("$it", "Káva $it", list = "w") }
        assertEquals(listOf("notes", "1", "2", "3", "4", "5"), searchTasks(ts, "kav").map { it.id })
        assertEquals(listOf("notes", "done"), searchTasks(ts, "kav", "l").map { it.id })
        assertEquals(emptyList<String>(), searchTasks(ts, " ").map { it.id })
    }

    private fun event(id: String, title: String, start: String, series: String? = null, busy: Boolean = false, place: String = ""): Rec {
        val f = mutableMapOf("title" to title, "start" to start, "location" to place)
        series?.let { f["series_id"] = it }
        return Rec(id = id, entity = Entities.EVENT, listId = "c", busy = busy, fields = f.mapValues { Field(JsonPrimitive(it.value), "1") })
    }
    private val cal = CalendarT("c", "Osobní", "#000000", null, "a0", "local", Role.OWNER, false, false, DEFAULT_ALARMS, null, false)

    @Test fun eventsUpcomingFirstSeriesOnceNeverBusy() {
        val events = listOf(
            event("old", "Káva", "2026-01-01T10:00"), event("recent", "Káva", "2026-11-01T10:00"),
            event("later", "Káva", "2027-02-01T10:00"), event("today", "Schůzka", "2026-12-21", place = "Kavárna"),
            event("over", "Káva", "2027-01-01T10:00", series = "later"), event("busy", "Káva", "2027-01-01T10:00", busy = true),
        )
        assertEquals(listOf("today", "later", "recent", "old"), searchEvents(events, "kav", "2026-12-21") { cal }.map { it.id })
        assertEquals(emptyList<String>(), searchEvents(events, "kav", "2026-12-21") { null }.map { it.id })
    }

    @Test fun groupsRecentAndNewEventTimes() {
        assertEquals(SearchGroup.EVENTS, searchGroups(true).first())
        assertEquals(SearchGroup.EVENTS, searchGroups(false).last())
        assertEquals(listOf("b", "a"), recentWith(listOf("a", "b"), " b "))
        assertEquals(listOf("f", "a", "b", "c", "d"), recentWith(listOf("a", "b", "c", "d", "e"), "f"))
        assertEquals("2026-12-21T15:00" to "2026-12-21T16:00", searchEventTimes("2026-12-21", 14))
        assertEquals("2026-12-21T23:00" to "2026-12-22T00:00", searchEventTimes("2026-12-21", 23))
    }
}
