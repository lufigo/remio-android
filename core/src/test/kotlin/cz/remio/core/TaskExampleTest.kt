package cz.remio.core

import cz.remio.core.model.TaskExample
import cz.remio.core.model.parseSmart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class TaskExampleTest {
    @Test fun smartEntryUnderstandsEveryOne() {
        for (t in listOf(TaskExample.cs, TaskExample.en)) for (task in t.tasks) for (time in t.times) {
            val line = TaskExample.line(task, time)
            val r = parseSmart(line, "2026-11-28")
            assertEquals(line, task.first, r.title)
            assertNotNull(line, r.fields["remind_date"])
            assertEquals(line, "#" in task.second, r.tags.isNotEmpty())
            assertEquals(line, "!" in task.second, "priority" in r.fields)
            assertEquals(line, "každ" in task.second || "every" in task.second, "repeat_rule" in r.fields)
        }
    }

    @Test fun neverRepeatsTheTaskRightAway() {
        fun title() = TaskExample.next("cs").let { x -> TaskExample.cs.tasks.first { x.startsWith(it.first) }.first }
        var last = title()
        repeat(200) { val next = title(); assert(next != last); last = next }
    }
}
