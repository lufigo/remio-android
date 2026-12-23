package cz.remio.core.calendar

import cz.remio.core.sync.Entities
import cz.remio.core.sync.Rec
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import uniffi.cal_core.ExpandIn
import uniffi.cal_core.SeriesIn
import uniffi.cal_core.expand

/**
 * remio's calendars mirrored into the device calendar and back (D-119). Everything that decides is here, free of
 * Android; the app only reads the rows of one calendar, asks [planMirror] and carries out what it says.
 */

/** An event in the terms of the Android Calendar Provider. Times are epoch millis; all-day ones are UTC midnights. */
data class DevEvent(
    val title: String, val location: String, val description: String, val allDay: Boolean,
    val start: Long, val end: Long?, val duration: String?, val tz: String, val endTz: String?,
    val rrule: String?, val exdate: String?, val rdate: String?, val free: Boolean,
    val tentative: Boolean = false, val cancelled: Boolean = false,
) {
    fun hash(): String = sha(listOf(title, location, description, allDay, start, end, duration, tz, endTz.orEmpty(), rrule.orEmpty(), exdate.orEmpty(), rdate.orEmpty(), free, tentative, cancelled))

    /** The end, whichever way the row says it: `DTEND`, or `DURATION` for a repeating event. */
    fun endMs(): Long = end ?: (start + durationMs(duration))
}

private fun sha(parts: List<Any?>): String = MessageDigest.getInstance("SHA-256")
    .digest(parts.joinToString("\u0001").toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

/** "P1D", "PT30M", "P3600S" and the like. */
fun durationMs(d: String?): Long = Regex("(\\d+)([WDHMS])").findAll(d.orEmpty()).sumOf {
    it.groupValues[1].toLong() * when (it.groupValues[2]) { "W" -> 604_800_000L; "D" -> 86_400_000L; "H" -> 3_600_000L; "M" -> 60_000L; else -> 1_000L }
}

/**
 * A row of the device calendar. [seen] is the fingerprint of the row as it was right after we wrote it (another value
 * now: somebody edited it in a calendar app), [wrote] the one of what remio wanted then (another: remio changed).
 */
data class DevRow(
    val rowId: Long, val syncId: String?, val originalSyncId: String?, val instanceMs: Long?,
    val deleted: Boolean, val seen: String?, val wrote: String?, val event: DevEvent,
)

/** What a row should be. [reminders] are minutes before the start, empty unless the system calendar rings too. */
data class DevWanted(
    val syncId: String, val originalSyncId: String?, val instanceMs: Long?, val originalAllDay: Boolean,
    val event: DevEvent, val reminders: List<Int>,
) {
    fun stamp(): String = sha(listOf(event.hash(), reminders.joinToString(","), originalSyncId, instanceMs))
}

sealed interface MirrorOp {
    data class Insert(val wanted: DevWanted) : MirrorOp
    data class Update(val rowId: Long, val wanted: DevWanted) : MirrorOp
    data class Delete(val rowId: Long) : MirrorOp
}

data class MirrorPlan(
    val changes: List<CalChange>, val ops: List<MirrorOp>, val known: Set<String>,
    val unsupportedRepeat: Boolean = false, val heldDeletes: Int = 0,
)

/** More events gone at once than this is a calendar wiped by the system, not a person deleting: they are written again. */
const val MIRROR_DELETE_LIMIT = 5

private const val MARKER = "-- remio --"
private val EX_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

private fun zoneOf(tz: String?, device: ZoneId): ZoneId = tz?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: device
private fun dayMs(date: String) = LocalDate.parse(date.take(10)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** The instant of a wall value of a series: the place of one occurrence in the device calendar. */
fun instanceMs(wall: String, tz: String?, device: ZoneId): Long = if (isAllDay(wall)) dayMs(wall) else zonedMs(wall, zoneOf(tz, device))
private fun wallOf(ms: Long, allDay: Boolean, tz: String?, device: ZoneId): String =
    if (allDay) Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString() else wallIn(ms, zoneOf(tz, device).id, device)

private fun instants(walls: List<String>, tz: String?, device: ZoneId): String? =
    walls.takeIf { it.isNotEmpty() }?.joinToString(",") { EX_FORMAT.format(Instant.ofEpochMilli(instanceMs(it, tz, device))) }

private fun description(e: EventT): String {
    val links = listOfNotNull(e.conferenceUrl?.takeIf { it.isNotBlank() }, e.url?.takeIf { it.isNotBlank() })
    if (links.isEmpty()) return e.notes.trimEnd()
    return listOf(e.notes.trimEnd(), "$MARKER\n${links.joinToString("\n")}").filter { it.isNotEmpty() }.joinToString("\n\n")
}

/** [e] as a row. [repeats]: a master with a rule or extra dates, written with a duration instead of an end. */
fun toDevEvent(e: EventT, device: ZoneId, busyTitle: String, repeats: Boolean): DevEvent {
    val allDay = isAllDay(e.start)
    val start = instanceMs(e.start, e.startTz, device)
    val end = maxOf(instanceMs(e.end.ifEmpty { e.start }, e.endTz ?: e.startTz, device), if (allDay) start + 86_400_000 else start)
    val tz = if (allDay) "UTC" else zoneOf(e.startTz, device).id
    return DevEvent(
        title = if (e.busy) busyTitle else e.title, location = if (e.busy) "" else e.location.orEmpty(), description = if (e.busy) "" else description(e),
        allDay = allDay, start = start, end = if (repeats) null else end,
        duration = if (!repeats) null else if (allDay) "P${(end - start) / 86_400_000}D" else "P${(end - start) / 1000}S",
        tz = tz, endTz = if (allDay) "UTC" else zoneOf(e.endTz ?: e.startTz, device).id,
        rrule = if (repeats) e.rrule else null,
        exdate = if (repeats) instants(e.exdates, e.startTz, device) else null,
        rdate = if (repeats) instants(e.rdates, e.startTz, device) else null,
        free = e.transparency == "free", tentative = e.status == "tentative", cancelled = e.status == "cancelled",
    )
}

private fun ruleKey(rrule: String?): Set<String> = rrule.orEmpty().removePrefix("RRULE:").split(";")
    .filter { it.isNotBlank() && it != "WKST=MO" && it != "INTERVAL=1" }.toSet()

/** What an edit in a calendar app changes in the event: only the fields that differ from what remio wanted. */
private fun patchFrom(e: EventT, wanted: DevEvent, actual: DevEvent, device: ZoneId): Patch {
    val out = mutableMapOf<String, Any?>()
    val title = actual.title.trim()
    if (title != wanted.title.trim()) out["title"] = title.take(500)
    if (actual.location.trim() != wanted.location.trim()) out["location"] = actual.location.trim().ifEmpty { null }
    val notes = actual.description.substringBefore(MARKER).trimEnd()
    if (notes != wanted.description.substringBefore(MARKER).trimEnd()) out["notes"] = notes
    if (actual.free != wanted.free) out["transparency"] = if (actual.free) "free" else "busy"
    val moved = actual.allDay != wanted.allDay || actual.start != wanted.start || actual.endMs() != wanted.endMs() ||
        (!actual.allDay && actual.tz != wanted.tz)
    if (moved) {
        // a floating event stays floating while the calendar app keeps it in the device's zone
        fun zone(mine: String?, theirs: String) = if (actual.allDay) null else if (mine == null && !isAllDay(e.start) && theirs == device.id) null else theirs
        val startTz = zone(e.startTz, actual.tz)
        val endTz = zone(e.endTz ?: e.startTz, actual.endTz?.takeIf { actual.tz == wanted.tz } ?: actual.tz)
        val end = if (actual.allDay) maxOf(actual.endMs(), actual.start + 86_400_000) else maxOf(actual.endMs(), actual.start)
        out["start"] = wallOf(actual.start, actual.allDay, startTz, device); out["start_tz"] = startTz
        out["end"] = wallOf(end, actual.allDay, endTz, device); out["end_tz"] = endTz
    }
    return out.toPatch()
}

/** Null when cal-core, and so the server, cannot repeat by this rule. */
private fun checkedRule(rrule: String, start: String, startTz: String?, end: String, endTz: String?): String? {
    val rule = rrule.removePrefix("RRULE:")
    return runCatching {
        expand(ExpandIn(SeriesIn(start, startTz, end, endTz, rule, emptyList(), emptyList()), emptyList(), "1970-01-01T00:00:00Z", "2100-01-01T00:00:00Z", startTz ?: "UTC", 2u))
        rule
    }.getOrNull()
}

/**
 * One calendar: its records against its rows. [fresh]: the device calendar has just been made, so nothing missing
 * from it was deleted by anyone. [remind]: the system calendar rings too.
 */
fun planMirror(
    cal: CalendarT, records: List<Rec>, alarms: List<EventAlarm>, rows: List<DevRow>, known: Set<String>, fresh: Boolean,
    device: ZoneId, remind: Boolean, busyTitle: String, untitled: String, newId: () -> String,
): MirrorPlan {
    val all = records.filter { it.entity == Entities.EVENT && it.listId == cal.id }
    val live = all.filter { !it.isDeleted }
    val masters = live.filter { it.str("series_id") == null }.associateBy { it.id }
    val events = mutableMapOf<String, EventT>()
    val wanted = linkedMapOf<String, DevWanted>()
    fun reminders(id: String, allDay: Boolean): List<Int> = if (!remind) emptyList() else
        alarms.filter { it.eventId == id }.mapNotNull { it.offsetMin }.filter { it <= 0 }.map { -it }.distinct().sorted()
    for (m in masters.values) {
        val e = toEvent(m)
        val repeats = !e.rrule.isNullOrEmpty() || e.rdates.isNotEmpty()
        if (e.start.isEmpty()) continue
        if (!repeats && e.status == "cancelled") continue
        events[m.id] = e
        wanted[m.id] = DevWanted(m.id, null, null, false, toDevEvent(e, device, busyTitle, repeats), reminders(m.id, isAllDay(e.start)))
    }
    for (o in live.filter { it.str("series_id") != null }) {
        val master = masters[o.str("series_id")] ?: continue
        val m = events[master.id] ?: continue
        val rid = o.str("recurrence_id") ?: continue
        val e = toEvent(o, master)
        events[o.id] = e
        wanted[o.id] = DevWanted(o.id, master.id, instanceMs(rid, m.startTz, device), isAllDay(rid), toDevEvent(e, device, busyTitle, false), reminders(o.id, isAllDay(e.start)).ifEmpty { reminders(master.id, isAllDay(e.start)) })
    }

    val changes = mutableListOf<CalChange>()
    val ops = mutableListOf<MirrorOp>()
    val next = known.toMutableSet()
    var unsupported = false
    var held = 0
    val exdates = mutableMapOf<String, MutableList<String>>() // collected, so two occurrences of a series do not overwrite each other

    fun occ(id: String, rid: String?): Occ {
        val e = events.getValue(id)
        val master = e.seriesId?.let { events[it] } ?: e
        val recurring = !master.rrule.isNullOrEmpty() || master.rdates.isNotEmpty()
        return Occ(
            key = id, ev = e, master = master, recurrenceId = rid, recurring = recurring,
            start = if (rid != null && e.seriesId == null) rid else e.start, startTz = e.startTz,
            end = if (rid != null && e.seriesId == null) shiftWall(rid, wallDiff(e.start, e.end)) else e.end, endTz = e.endTz,
            allDay = isAllDay(e.start), startMs = 0, endMs = 0, cal = cal,
        )
    }

    /** New events made in a calendar app get the calendar's default alerts, like ones made in remio. */
    fun addAlarms(id: String, allDay: Boolean) {
        for (offset in if (allDay) cal.defaultAlarms.allDay else cal.defaultAlarms.timed) {
            changes += CalChange(Entities.EVENT_ALARM, newId(), cal.id, patchOf("event_id" to id, "offset_min" to offset, "urgent" to false))
        }
    }

    // rows by the event they belong to; a copy carrying an id twice counts as a new event
    val byId = linkedMapOf<String, DevRow>()
    val strangers = mutableListOf<DevRow>()
    for (r in rows) {
        val id = r.syncId
        if (id.isNullOrEmpty() || id in byId || (id !in wanted && id !in known)) strangers += r else byId[id] = r
    }

    // ---- what the calendar app removed ----
    fun goneInApp(id: String): Boolean {
        val w = wanted.getValue(id)
        val r = byId[id]
        if (r == null) return id in known && !fresh && !w.event.cancelled
        return r.deleted || (r.event.cancelled && !w.event.cancelled && r.event.hash() != r.seen)
    }
    val gone = if (cal.canEdit) wanted.keys.filter { !events.getValue(it).busy && goneInApp(it) } else emptyList()
    val goneMasters = gone.filter { wanted.getValue(it).originalSyncId == null }.toSet()
    val removed = gone.filter { wanted.getValue(it).originalSyncId !in goneMasters }
    if (removed.size > MIRROR_DELETE_LIMIT) held = removed.size
    else for (id in removed) {
        val w = wanted.getValue(id)
        if (w.originalSyncId == null) changes += deleteOccurrence(records, occ(id, events.getValue(id).start), Scope.ALL)
        else {
            exdates.getOrPut(w.originalSyncId) { mutableListOf() } += events.getValue(id).recurrenceId ?: continue
            changes += CalChange(Entities.EVENT, id, cal.id, emptyMap(), deleted = true)
        }
    }
    val trashed = changes.filter { it.deleted }.map { it.id }.toSet()
    for (id in trashed) { byId[id]?.let { ops += MirrorOp.Delete(it.rowId) }; next -= id }

    // ---- what both sides hold ----
    for ((id, w) in wanted) {
        if (id in trashed || w.originalSyncId in trashed) continue
        val r = byId[id]
        if (r == null || r.deleted) {
            if (r != null) ops += MirrorOp.Delete(r.rowId)
            ops += MirrorOp.Insert(w); next += id
            continue
        }
        next += id
        val edited = r.event.hash() != r.seen
        val remioChanged = w.stamp() != r.wrote
        if (remioChanged || !edited) { if (remioChanged) ops += MirrorOp.Update(r.rowId, w); continue } // both changed: remio wins
        val e = events.getValue(id)
        if (!cal.canEdit || e.busy) { ops += MirrorOp.Update(r.rowId, w); continue }
        var patch = patchFrom(e, w.event, r.event, device)
        if (w.originalSyncId == null && ruleKey(r.event.rrule) != ruleKey(w.event.rrule)) {
            val start = patch["start"].text() ?: e.start
            val end = patch["end"].text() ?: e.end
            val rule = r.event.rrule?.takeIf { it.isNotBlank() }
            val ok = rule?.let { checkedRule(it, start, e.startTz, end, e.endTz) }
            if (rule != null && ok == null) { unsupported = true; ops += MirrorOp.Update(r.rowId, w); continue }
            patch = patch + patchOf("rrule" to ok)
        }
        if (patch.isNotEmpty()) {
            val master = w.originalSyncId == null && (!e.rrule.isNullOrEmpty() || e.rdates.isNotEmpty())
            changes += if (master) editOccurrence(records, occ(id, e.start), Scope.ALL, patch) { newId() }
            else listOf(CalChange(Entities.EVENT, id, cal.id, patch))
        }
        ops += MirrorOp.Update(r.rowId, w) // settles the row and its fingerprints
    }

    // rows of events that are no longer in remio
    for ((id, r) in byId) if (id !in wanted) { ops += MirrorOp.Delete(r.rowId); next -= id }

    // ---- rows made in a calendar app ----
    for (r in strangers) {
        ops += MirrorOp.Delete(r.rowId) // replaced by our own row on the next pass
        if (!cal.canEdit || r.deleted) continue
        val masterId = r.originalSyncId?.takeIf { it.isNotEmpty() }
        val e = r.event
        if (masterId != null) {
            val m = events[masterId] ?: continue
            val at = r.instanceMs ?: continue
            if (m.busy || masterId in trashed) continue
            val rid = wallOf(at, isAllDay(m.start), m.startTz, device)
            val existing = live.find { it.str("series_id") == masterId && it.str("recurrence_id")?.let { x -> wallDiff(x, rid) == 0L } == true }
            if (e.cancelled) {
                exdates.getOrPut(masterId) { mutableListOf() } += rid
                if (existing != null) changes += CalChange(Entities.EVENT, existing.id, cal.id, emptyMap(), deleted = true)
                continue
            }
            val end = shiftWall(rid, wallDiff(m.start, m.end))
            val virtual = m.copy(start = rid, end = end, rrule = null, rdates = emptyList(), exdates = emptyList())
            val patch = patchFrom(virtual, toDevEvent(virtual, device, busyTitle, false), e, device)
            if (existing != null) changes += CalChange(Entities.EVENT, existing.id, cal.id, patch)
            else changes += CalChange(Entities.EVENT, newId(), cal.id, patchOf("uid" to m.uid, "series_id" to masterId, "recurrence_id" to rid, "start" to rid, "start_tz" to m.startTz, "end" to end, "end_tz" to m.endTz) + patch)
        } else {
            if (e.cancelled) continue
            val allDay = e.allDay
            val tz = e.tz.takeIf { !allDay }
            val start = wallOf(e.start, allDay, tz, device)
            val end = wallOf(maxOf(e.endMs(), e.start + if (allDay) 86_400_000 else 0), allDay, e.endTz?.takeIf { !allDay } ?: tz, device)
            val id = newId()
            val fields = newEventFields(e.title.trim().ifEmpty { untitled }.take(500), start, end, allDay, tz ?: device.id).toMutableMap()
            fields["notes"] = e.description.substringBefore(MARKER).trimEnd()
            fields["location"] = e.location.trim().ifEmpty { null }
            fields["transparency"] = if (e.free) "free" else "busy"
            e.rrule?.takeIf { it.isNotBlank() }?.let { rule ->
                val ok = checkedRule(rule, start, tz, end, tz)
                if (ok == null) unsupported = true else fields["rrule"] = ok
            }
            changes += CalChange(Entities.EVENT, id, cal.id, fields.toPatch())
            addAlarms(id, allDay)
        }
    }
    for ((masterId, rids) in exdates) {
        val m = events.getValue(masterId)
        changes += CalChange(Entities.EVENT, masterId, cal.id, patchOf("exdates" to (m.exdates + rids).distinct()))
    }
    return MirrorPlan(changes, ops, next, unsupported, held)
}

private fun kotlinx.serialization.json.JsonElement?.text(): String? = (this as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
