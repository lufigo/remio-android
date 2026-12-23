package cz.remio.android.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import androidx.core.content.edit
import cz.remio.android.R
import cz.remio.android.auth.Auth
import cz.remio.android.auth.SessionManager
import cz.remio.android.auth.SettingsStore
import cz.remio.android.buildCalData
import cz.remio.core.calendar.CalendarT
import cz.remio.core.calendar.DevEvent
import cz.remio.core.calendar.DevRow
import cz.remio.core.calendar.DevWanted
import cz.remio.core.calendar.MirrorOp
import cz.remio.core.calendar.planMirror
import cz.remio.core.sync.Edit
import cz.remio.core.sync.Uuid7
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mirrors the remio calendars the user picked into the device calendar, one device calendar each, and takes edits
 * made there back (D-119). The rules are in [planMirror]; this class reads and writes the Calendar Provider. The task
 * mirror ([CalendarSync]) is a separate account, so neither touches the other's calendars.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@Singleton
class CalendarMirror @Inject constructor(
    @ApplicationContext private val ctx: Context, private val session: SessionManager, private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val nudge = Channel<Unit>(Channel.CONFLATED)
    private val prefs = ctx.getSharedPreferences("mirror", Context.MODE_PRIVATE)
    private var started = false

    /** A message for the UI (an edit remio could not keep, a mass deletion it did not follow). */
    val notice = MutableStateFlow<Int?>(null)

    fun hasPermission() = ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
        ctx.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun syncAdapter(uri: Uri): Uri = uri.buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, ACCOUNT).appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL).build()

    @Synchronized
    fun start() {
        if (started) return
        started = true
        scope.launch {
            session.auth.flatMapLatest { a ->
                if (a !is Auth.LoggedIn) {
                    if (a is Auth.LoggedOut && !a.expired) runCatching { removeAll(); settings.setMirrored(emptySet()) }
                    emptyFlow()
                } else merge(a.repo.records.map { }, nudge.receiveAsFlow(), settings.mirrored.map { }, settings.mirrorRemind.map { }).debounce(1_500).map { a }
            }.collect { a -> runCatching { reconcile(a) }.onFailure { android.util.Log.w("remio", "calendar mirror: ${it.javaClass.simpleName}") } }
        }
    }

    fun nudge() { nudge.trySend(Unit) }

    private var observing = false
    /** Only once the permission is there: without it the registration throws. */
    private fun observe() {
        if (observing) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(selfChange: Boolean) { nudge.trySend(Unit) } }
        observing = runCatching { ctx.contentResolver.registerContentObserver(Events.CONTENT_URI, true, observer) }.isSuccess
    }

    private suspend fun removeAll() = mutex.withLock {
        if (hasPermission()) ctx.contentResolver.delete(syncAdapter(Calendars.CONTENT_URI), "${Calendars.ACCOUNT_NAME}=?", arrayOf(ACCOUNT))
        prefs.edit { clear() }
    }

    private suspend fun reconcile(a: Auth.LoggedIn) = mutex.withLock {
        if (!hasPermission()) return
        observe()
        val records = a.repo.records.first()
        if (records.isEmpty()) return // not loaded yet, which is not the same as no calendars
        val data = buildCalData(records, a.userId)
        val wanted = data.calendars.filter { it.id in settings.mirrored.value }
        val created = mutableSetOf<String>()
        val device = ensureCalendars(wanted, created)
        val edits = mutableListOf<Edit>()
        val later = mutableListOf<() -> Unit>()
        for (cal in wanted) {
            val calId = device[cal.id] ?: continue
            val plan = planMirror(
                cal, data.events, data.alarms, readRows(calId), prefs.getStringSet(cal.id, emptySet())!!, cal.id in created,
                ZoneId.systemDefault(), settings.mirrorRemind.value, ctx.getString(R.string.cal_busy), ctx.getString(R.string.cal_untitled),
            ) { Uuid7.generate() }
            edits += plan.changes.map { Edit(it.entity, it.id, it.calendarId, it.fields, delete = it.deleted) }
            if (plan.unsupportedRepeat) notice.value = R.string.cal_repeat_unsupported
            if (plan.heldDeletes > 0) notice.value = R.string.mirror_held
            later += {
                val known = plan.known.toMutableSet()
                // deletions first: an event removed here takes its exceptions with it
                for (op in plan.ops.filterIsInstance<MirrorOp.Delete>()) delete(op.rowId)
                for (op in plan.ops) when (op) {
                    is MirrorOp.Insert -> if (!insert(calId, op.wanted)) known -= op.wanted.syncId
                    is MirrorOp.Update -> update(op.rowId, op.wanted)
                    is MirrorOp.Delete -> {}
                }
                prefs.edit { putStringSet(cal.id, known) }
            }
        }
        // remio first: a row made in a calendar app is only removed once its event is safely stored
        if (edits.isNotEmpty()) a.repo.commit(edits)
        later.forEach { it() }
        if (edits.isNotEmpty()) a.repo.sync()
    }

    // ---- Calendar Provider ----

    private fun ensureCalendars(calendars: List<CalendarT>, created: MutableSet<String>): Map<String, Long> {
        val cr = ctx.contentResolver
        val have = mutableMapOf<String, Long>()
        cr.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.NAME), "${Calendars.ACCOUNT_NAME}=? AND ${Calendars.ACCOUNT_TYPE}=?", arrayOf(ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL), null)?.use { c ->
            while (c.moveToNext()) have[c.getString(1) ?: ""] = c.getLong(0)
        }
        val out = mutableMapOf<String, Long>()
        for (cal in calendars) {
            val color = runCatching { android.graphics.Color.parseColor(cal.color) }.getOrDefault(0xFF0A5DC2.toInt())
            val vals = ContentValues().apply {
                put(Calendars.CALENDAR_DISPLAY_NAME, cal.name); put(Calendars.CALENDAR_COLOR, color)
                put(Calendars.CALENDAR_ACCESS_LEVEL, if (cal.canEdit) Calendars.CAL_ACCESS_OWNER else Calendars.CAL_ACCESS_READ)
            }
            val existing = have[cal.id]
            if (existing != null) { cr.update(syncAdapter(ContentUris.withAppendedId(Calendars.CONTENT_URI, existing)), vals, null, null); out[cal.id] = existing }
            else {
                vals.put(Calendars.ACCOUNT_NAME, ACCOUNT); vals.put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL); vals.put(Calendars.NAME, cal.id)
                vals.put(Calendars.OWNER_ACCOUNT, ACCOUNT); vals.put(Calendars.VISIBLE, 1); vals.put(Calendars.SYNC_EVENTS, 1)
                vals.put(Calendars.CALENDAR_TIME_ZONE, ZoneId.systemDefault().id)
                cr.insert(syncAdapter(Calendars.CONTENT_URI), vals)?.let { out[cal.id] = ContentUris.parseId(it); created += cal.id }
            }
        }
        for ((id, calId) in have) if (id !in out) { // switched off, or gone from remio
            cr.delete(syncAdapter(ContentUris.withAppendedId(Calendars.CONTENT_URI, calId)), null, null)
            prefs.edit { remove(id) }
        }
        return out
    }

    private fun readRows(calId: Long): List<DevRow> {
        val out = mutableListOf<DevRow>()
        ctx.contentResolver.query(Events.CONTENT_URI, COLUMNS, "${Events.CALENDAR_ID}=?", arrayOf(calId.toString()), null)?.use { c ->
            while (c.moveToNext()) out += row(c)
        }
        return out
    }

    private fun readRow(rowId: Long): DevRow? =
        ctx.contentResolver.query(ContentUris.withAppendedId(Events.CONTENT_URI, rowId), COLUMNS, null, null, null)?.use { c -> if (c.moveToFirst()) row(c) else null }

    private fun row(c: Cursor): DevRow {
        fun text(i: Int) = c.getString(i).orEmpty()
        val allDay = c.getInt(4) == 1
        val status = if (c.isNull(14)) -1 else c.getInt(14)
        return DevRow(
            rowId = c.getLong(0), syncId = c.getString(15), originalSyncId = c.getString(16), instanceMs = if (c.isNull(17)) null else c.getLong(17),
            deleted = c.getInt(18) == 1, seen = c.getString(19), wrote = c.getString(20),
            event = DevEvent(
                title = text(1), location = text(2), description = text(3), allDay = allDay, start = c.getLong(5),
                end = if (c.isNull(6)) null else c.getLong(6), duration = c.getString(7), tz = c.getString(8) ?: if (allDay) "UTC" else ZoneId.systemDefault().id,
                endTz = c.getString(9), rrule = c.getString(10), exdate = c.getString(11), rdate = c.getString(12),
                free = c.getInt(13) == Events.AVAILABILITY_FREE, tentative = status == Events.STATUS_TENTATIVE, cancelled = status == Events.STATUS_CANCELED,
            ),
        )
    }

    private fun values(w: DevWanted) = ContentValues().apply {
        val e = w.event
        put(Events.TITLE, e.title); put(Events.EVENT_LOCATION, e.location); put(Events.DESCRIPTION, e.description)
        put(Events.ALL_DAY, if (e.allDay) 1 else 0); put(Events.DTSTART, e.start); put(Events.DTEND, e.end); put(Events.DURATION, e.duration)
        put(Events.EVENT_TIMEZONE, e.tz); put(Events.EVENT_END_TIMEZONE, e.endTz)
        put(Events.RRULE, e.rrule); put(Events.EXDATE, e.exdate); put(Events.RDATE, e.rdate)
        put(Events.AVAILABILITY, if (e.free) Events.AVAILABILITY_FREE else Events.AVAILABILITY_BUSY)
        put(Events.STATUS, if (e.cancelled) Events.STATUS_CANCELED else if (e.tentative) Events.STATUS_TENTATIVE else Events.STATUS_CONFIRMED)
        put(Events.HAS_ALARM, if (w.reminders.isEmpty()) 0 else 1)
        put(Events.SYNC_DATA2, w.stamp())
    }

    private fun insert(calId: Long, w: DevWanted): Boolean {
        val vals = values(w).apply {
            put(Events.CALENDAR_ID, calId); put(Events._SYNC_ID, w.syncId)
            if (w.originalSyncId != null) {
                put(Events.ORIGINAL_SYNC_ID, w.originalSyncId); put(Events.ORIGINAL_INSTANCE_TIME, w.instanceMs); put(Events.ORIGINAL_ALL_DAY, if (w.originalAllDay) 1 else 0)
            }
        }
        val uri = ctx.contentResolver.insert(syncAdapter(Events.CONTENT_URI), vals) ?: return false
        settle(ContentUris.parseId(uri), w)
        return true
    }

    private fun update(rowId: Long, w: DevWanted) {
        ctx.contentResolver.update(syncAdapter(ContentUris.withAppendedId(Events.CONTENT_URI, rowId)), values(w), null, null)
        settle(rowId, w)
    }

    /** Alerts, then the fingerprint of the row as the provider now holds it: what differs from it later was typed by somebody. */
    private fun settle(rowId: Long, w: DevWanted) {
        ctx.contentResolver.delete(syncAdapter(Reminders.CONTENT_URI), "${Reminders.EVENT_ID}=?", arrayOf(rowId.toString()))
        for (minutes in w.reminders) ctx.contentResolver.insert(syncAdapter(Reminders.CONTENT_URI), ContentValues().apply {
            put(Reminders.EVENT_ID, rowId); put(Reminders.MINUTES, minutes); put(Reminders.METHOD, Reminders.METHOD_ALERT)
        })
        val now = readRow(rowId) ?: return
        ctx.contentResolver.update(syncAdapter(ContentUris.withAppendedId(Events.CONTENT_URI, rowId)), ContentValues().apply { put(Events.SYNC_DATA1, now.event.hash()) }, null, null)
    }

    private fun delete(rowId: Long) {
        ctx.contentResolver.delete(syncAdapter(ContentUris.withAppendedId(Events.CONTENT_URI, rowId)), null, null)
    }

    private companion object {
        const val ACCOUNT = "remio calendars"
        val COLUMNS = arrayOf(
            Events._ID, Events.TITLE, Events.EVENT_LOCATION, Events.DESCRIPTION, Events.ALL_DAY, Events.DTSTART, Events.DTEND, Events.DURATION,
            Events.EVENT_TIMEZONE, Events.EVENT_END_TIMEZONE, Events.RRULE, Events.EXDATE, Events.RDATE, Events.AVAILABILITY, Events.STATUS,
            Events._SYNC_ID, Events.ORIGINAL_SYNC_ID, Events.ORIGINAL_INSTANCE_TIME, Events.DELETED, Events.SYNC_DATA1, Events.SYNC_DATA2,
        )
    }
}
