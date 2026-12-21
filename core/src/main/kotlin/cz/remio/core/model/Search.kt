package cz.remio.core.model

import cz.remio.core.calendar.CalendarT
import cz.remio.core.calendar.toEvent
import cz.remio.core.sync.Entities
import cz.remio.core.sync.Rec
import java.text.Normalizer
import java.time.LocalDate

/**
 * Global search (D-111). The same matching, order and limits as the web (`highlight.ts`, `GlobalSearch.svelte`):
 * every word of the query begins some word of the text, ignoring case and diacritics.
 */
private val MARKS = Regex("\\p{M}+")
private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

/** Lower case without diacritics, one unit per unit of the input (so indexes carry over); null when a character would change length. */
private fun fold(s: String): String? {
    val out = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        val n = Character.charCount(s.codePointAt(i))
        val f = Normalizer.normalize(s.substring(i, i + n), Normalizer.Form.NFD).replace(MARKS, "").lowercase()
        if (f.length != n) return null
        out.append(f)
        i += n
    }
    return out.toString()
}

private fun words(q: String) = (fold(q) ?: q.lowercase()).split(NOT_WORD).filter { it.isNotEmpty() }
private fun isWordChar(f: String, i: Int) = i >= 0 && f.substring(i, i + 1).let { !NOT_WORD.matches(it) }

/** Where each query word starts a word of [text]; empty when a word is missing, null when [text] cannot be folded. */
private fun spans(text: String, q: String): List<IntRange>? {
    val f = fold(text) ?: return null
    val out = mutableListOf<IntRange>()
    for (w in words(q)) {
        var found = false
        var i = f.indexOf(w)
        while (i != -1) {
            if (!isWordChar(f, i - 1)) { out += i until i + w.length; found = true }
            i = f.indexOf(w, i + 1)
        }
        if (!found) return emptyList()
    }
    return out
}

/** True when every word of the query begins some word of the text. */
fun searchMatches(text: String, q: String): Boolean {
    val s = spans(text, q) ?: return text.lowercase().contains(q.trim().lowercase())
    return s.isNotEmpty() || words(q).isEmpty()
}

/** The ranges of [text] to mark, ordered and without overlaps. */
fun searchMarks(text: String, q: String): List<IntRange> {
    val out = mutableListOf<IntRange>()
    var at = 0
    for (r in spans(text, q).orEmpty().sortedBy { it.first }) {
        if (r.last < at) continue
        out += maxOf(r.first, at)..r.last
        at = r.last + 1
    }
    return out
}

const val SEARCH_TASKS = 6
const val SEARCH_EVENTS = 6
const val SEARCH_NOTES = 8
const val SEARCH_RECENT = 5

/** Tasks whose title or notes match, open ones first, at most [SEARCH_TASKS]; [listId] narrows to one list. */
fun searchTasks(tasks: List<Task>, query: String, listId: String? = null): List<Task> =
    if (query.isBlank()) emptyList() else tasks.filter { (listId == null || it.listId == listId) && (searchMatches(it.title, query) || searchMatches(it.notes, query)) }
        .sortedBy { it.completedAt != null }.take(SEARCH_TASKS)

/** An event found by the search; [start] is its wall time. */
data class EventHit(val id: String, val title: String, val location: String, val start: String, val calendar: CalendarT, val color: String, val recurring: Boolean)

/**
 * Events the user sees with content (never busy time), every series once, upcoming from the nearest and then the past
 * from the latest. [calendarOf] is the calendar an event shows in: a member's or an invitation's, null when neither.
 */
fun searchEvents(events: List<Rec>, query: String, today: String, calendarOf: (Rec) -> CalendarT?): List<EventHit> {
    if (query.isBlank()) return emptyList()
    val hits = events.mapNotNull { r ->
        if (r.entity != Entities.EVENT || r.isDeleted || r.busy) return@mapNotNull null
        val e = toEvent(r)
        if (e.seriesId != null) return@mapNotNull null
        val cal = calendarOf(r) ?: return@mapNotNull null
        val place = e.location.orEmpty()
        if (!(searchMatches(e.title, query) || searchMatches(place, query) || searchMatches(e.notes, query))) return@mapNotNull null
        EventHit(r.id, e.title, place, e.start, cal, e.color ?: cal.color, e.rrule != null)
    }
    val (ahead, past) = hits.partition { it.start >= today }
    return (ahead.sortedBy { it.start } + past.sortedByDescending { it.start }).take(SEARCH_EVENTS)
}

enum class SearchGroup { EVENTS, NOTES, TASKS }

/** Events lead in the calendar and come last elsewhere. */
fun searchGroups(inCalendar: Boolean): List<SearchGroup> =
    if (inCalendar) listOf(SearchGroup.EVENTS, SearchGroup.NOTES, SearchGroup.TASKS) else listOf(SearchGroup.NOTES, SearchGroup.TASKS, SearchGroup.EVENTS)

/** The recent searches with [query] on top, at most [SEARCH_RECENT]. */
fun recentWith(recent: List<String>, query: String): List<String> {
    val q = query.trim()
    return if (q.isEmpty()) recent else (listOf(q) + recent.filter { it != q }).take(SEARCH_RECENT)
}

/** "New event" from the search: an hour from the next full hour today (at the latest from 23:00). Start and end. */
fun searchEventTimes(today: String, hourNow: Int): Pair<String, String> {
    val start = LocalDate.parse(today).atTime(minOf(23, hourNow + 1), 0)
    val f = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    return start.format(f) to start.plusHours(1).format(f)
}
