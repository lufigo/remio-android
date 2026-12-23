package cz.remio.core.calendar

import cz.remio.core.sync.Entities
import cz.remio.core.sync.Field
import cz.remio.core.sync.Rec
import java.time.ZoneId
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val ZONE = ZoneId.of("Europe/Prague")
private const val H = "0000000000001-0000-d"

/** The records and the device calendar of one remio calendar, changed by a plan the way the app carries it out. */
private class World(val role: Role = Role.OWNER) {
    val records = mutableMapOf<String, Rec>()
    val rows = mutableListOf<DevRow>()
    var known = emptySet<String>()
    var fresh = true
    private var rowId = 0L
    private var id = 0
    val cal get() = CalendarT("C", "Work", "#000000", null, "a0", "local", role, false, false, Alarms(listOf(-15), emptyList()), "M", false)

    fun event(id: String, vararg f: Pair<String, Any?>) {
        val fields = newEventFields("Standup", "2026-12-23T10:00", "2026-12-23T10:30", false, ZONE.id) + f
        records[id] = Rec(Entities.EVENT, id, "C", 1, fields.mapValues { Field(json(it.value), H) })
    }
    fun change(id: String, vararg f: Pair<String, Any?>) {
        val r = records.getValue(id)
        records[id] = r.copy(fields = r.fields + f.associate { (k, v) -> k to Field(json(v), H) })
    }
    fun field(id: String, name: String) = records.getValue(id).str(name)
    fun live() = records.values.filter { it.entity == Entities.EVENT && !it.isDeleted }

    fun pass(): MirrorPlan {
        val plan = planMirror(cal, records.values.toList(), emptyList(), rows.toList(), known, fresh, ZONE, false, "Busy", "Untitled") { "N${++id}" }
        for (c in plan.changes) {
            val r = records[c.id] ?: Rec(c.entity, c.id, c.calendarId)
            records[c.id] = if (c.deleted) r.copy(deleted = "x") else r.copy(fields = r.fields + c.fields.mapValues { Field(it.value, H) })
        }
        fun row(rowId: Long, w: DevWanted) = DevRow(rowId, w.syncId, w.originalSyncId, w.instanceMs, false, w.event.hash(), w.stamp(), w.event)
        for (op in plan.ops) when (op) {
            is MirrorOp.Insert -> rows += row(++rowId, op.wanted)
            is MirrorOp.Update -> rows[rows.indexOfFirst { it.rowId == op.rowId }] = row(op.rowId, op.wanted)
            is MirrorOp.Delete -> rows.removeAll { it.rowId == op.rowId }
        }
        known = plan.known; fresh = false
        return plan
    }
    /** What a calendar app does to a row: the event changes, our fingerprints stay. */
    fun inApp(syncId: String, change: (DevEvent) -> DevEvent) {
        val i = rows.indexOfFirst { it.syncId == syncId }
        rows[i] = rows[i].copy(event = change(rows[i].event))
    }
    fun addInApp(event: DevEvent, originalSyncId: String? = null, instance: Long? = null) {
        rows += DevRow(++rowId, null, originalSyncId, instance, false, null, null, event)
    }
    /** Once both sides agree, another pass does nothing. */
    fun settle() { pass(); val again = pass(); assertEquals(emptyList<CalChange>(), again.changes); assertEquals(emptyList<MirrorOp>(), again.ops) }
}

private fun at(wall: String) = zonedMs(wall, ZONE)
private fun appEvent(title: String, start: String, end: String) =
    DevEvent(title, "", "", false, at(start), at(end), null, ZONE.id, ZONE.id, null, null, null, false)

class DeviceMirrorTest {
    @Test fun writesEventsAndStaysQuiet() {
        val w = World()
        w.event("A", "location" to "Office")
        w.pass()
        assertEquals("Standup", w.rows.single().event.title)
        assertEquals(at("2026-12-23T10:00"), w.rows.single().event.start)
        w.settle()
    }

    @Test fun anEditInTheCalendarAppGoesBack() {
        val w = World()
        w.event("A"); w.pass()
        w.inApp("A") { it.copy(title = "Retro", start = at("2026-12-23T11:00"), end = at("2026-12-23T12:00")) }
        w.pass()
        assertEquals("Retro", w.field("A", "title"))
        assertEquals("2026-12-23T11:00", w.field("A", "start"))
        assertEquals("2026-12-23T12:00", w.field("A", "end"))
        assertEquals(ZONE.id, w.field("A", "start_tz"))
        w.settle()
    }

    @Test fun remioWinsWhenBothChanged() {
        val w = World()
        w.event("A"); w.pass()
        w.change("A", "title" to "Mine")
        w.inApp("A") { it.copy(title = "Theirs") }
        w.pass()
        assertEquals("Mine", w.field("A", "title"))
        assertEquals("Mine", w.rows.single().event.title)
        w.settle()
    }

    @Test fun aNewEventInTheAppBecomesARemioEventWithDefaultAlerts() {
        val w = World()
        w.pass()
        w.addInApp(appEvent("Dentist", "2026-12-28T09:00", "2026-12-28T10:00"))
        w.pass()
        val e = w.live().single()
        assertEquals("Dentist", e.str("title"))
        assertEquals("2026-12-28T09:00", e.str("start"))
        assertEquals(1, w.records.values.count { it.entity == Entities.EVENT_ALARM })
        w.settle()
        assertEquals(e.id, w.rows.single().syncId)
    }

    @Test fun deletingInTheAppTrashesButNotWhenEverythingVanishes() {
        val w = World()
        for (i in 1..8) w.event("E$i")
        w.pass()
        w.rows.removeAll { it.syncId == "E1" }
        w.pass()
        assertTrue(w.records.getValue("E1").isDeleted)
        w.rows.clear()
        val plan = w.pass()
        assertEquals(7, plan.heldDeletes)
        assertEquals(7, w.live().size)
        assertEquals(7, w.rows.size) // written again
    }

    @Test fun aReadOnlyCalendarTakesNothingBack() {
        val w = World(Role.READ)
        w.event("A"); w.pass()
        w.inApp("A") { it.copy(title = "Changed") }
        w.addInApp(appEvent("New", "2026-12-28T09:00", "2026-12-28T10:00"))
        val plan = w.pass()
        assertTrue(plan.changes.isEmpty())
        assertEquals("Standup", w.rows.single().event.title)
        w.rows.clear()
        w.pass()
        assertEquals(1, w.live().size)
        assertEquals(1, w.rows.size)
    }

    @Test fun aSeriesKeepsItsRuleAndOverrides() {
        val w = World()
        w.event("S", "rrule" to "FREQ=WEEKLY;BYDAY=WE")
        w.event("O", "series_id" to "S", "recurrence_id" to "2026-12-30T10:00", "title" to "Moved", "start" to "2026-12-30T11:00", "end" to "2026-12-30T11:30")
        w.pass()
        val master = w.rows.first { it.syncId == "S" }.event
        assertEquals("FREQ=WEEKLY;BYDAY=WE", master.rrule)
        assertEquals("P1800S", master.duration)
        val override = w.rows.first { it.syncId == "O" }
        assertEquals("S", override.originalSyncId)
        assertEquals(at("2026-12-30T10:00"), override.instanceMs)
        w.settle()
    }

    @Test fun deletingOneOccurrenceInTheAppAddsAnExdate() {
        val w = World()
        w.event("S", "rrule" to "FREQ=WEEKLY;BYDAY=WE"); w.pass()
        w.addInApp(appEvent("Standup", "2027-01-06T10:00", "2027-01-06T10:30").copy(cancelled = true), "S", at("2027-01-06T10:00"))
        w.pass()
        val ex = w.records.getValue("S").fields.getValue("exdates").v.toString()
        assertEquals("""["2027-01-06T10:00"]""", ex)
        w.settle()
    }

    @Test fun deletingTwoChangedOccurrencesKeepsBothOut() {
        val w = World()
        w.event("S", "rrule" to "FREQ=DAILY")
        for ((id, day) in listOf("O1" to "2026-12-24", "O2" to "2026-12-25")) w.event(id, "series_id" to "S", "recurrence_id" to "${day}T10:00", "start" to "${day}T11:00", "end" to "${day}T11:30")
        w.pass()
        w.rows.removeAll { it.syncId == "O1" || it.syncId == "O2" }
        w.pass()
        assertEquals("""["2026-12-24T10:00","2026-12-25T10:00"]""", w.records.getValue("S").fields.getValue("exdates").v.toString())
        assertEquals(listOf("S"), w.live().map { it.id })
        w.settle()
    }

    @Test fun editingOneOccurrenceInTheAppMakesAnOverride() {
        val w = World()
        w.event("S", "rrule" to "FREQ=WEEKLY;BYDAY=WE"); w.pass()
        w.addInApp(appEvent("Standup", "2027-01-06T14:00", "2027-01-06T14:30"), "S", at("2027-01-06T10:00"))
        w.pass()
        val o = w.live().single { it.str("series_id") == "S" }
        assertEquals("2027-01-06T10:00", o.str("recurrence_id"))
        assertEquals("2027-01-06T14:00", o.str("start"))
        assertEquals(null, o.fields["title"]) // only what changed (D-101)
        w.settle()
    }

    @Test fun movingTheWholeSeriesInTheAppMovesTheMaster() {
        val w = World()
        w.event("S", "rrule" to "FREQ=DAILY", "exdates" to listOf("2026-12-25T10:00")); w.pass()
        w.inApp("S") { it.copy(start = at("2026-12-23T12:00")) }
        w.pass()
        assertEquals("2026-12-23T12:00", w.field("S", "start"))
        assertEquals("""["2026-12-25T12:00"]""", w.records.getValue("S").fields.getValue("exdates").v.toString())
        w.settle()
    }

    @Test fun aRuleRemioCannotRepeatIsPutBack() {
        val w = World()
        w.event("S", "rrule" to "FREQ=DAILY"); w.pass()
        w.inApp("S") { it.copy(rrule = "FREQ=NONSENSE") }
        val plan = w.pass()
        assertTrue(plan.unsupportedRepeat)
        assertEquals("FREQ=DAILY", w.field("S", "rrule"))
        assertEquals("FREQ=DAILY", w.rows.single().event.rrule)
        w.settle()
    }

    @Test fun allDayEventsAreUtcDays() {
        val w = World()
        w.event("A", "start" to "2026-12-24", "end" to "2026-12-25", "start_tz" to null, "end_tz" to null); w.pass()
        val e = w.rows.single().event
        assertTrue(e.allDay)
        assertEquals("UTC", e.tz)
        assertEquals(86_400_000L, e.end!! - e.start)
        w.inApp("A") { it.copy(start = it.start + 86_400_000, end = it.end!! + 86_400_000) }
        w.pass()
        assertEquals("2026-12-25", w.field("A", "start"))
        assertEquals("2026-12-26", w.field("A", "end"))
        assertEquals(JsonPrimitive("2026-12-25"), w.records.getValue("A").fields.getValue("start").v)
        w.settle()
    }
}
