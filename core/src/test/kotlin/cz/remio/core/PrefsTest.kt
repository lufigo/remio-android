package cz.remio.core

import cz.remio.core.net.Prefs
import cz.remio.core.net.RemioJson
import org.junit.Assert.assertEquals
import org.junit.Test

class PrefsTest {
    // PATCH /me is strict: a null for a preference that is not being changed is refused with the whole request
    @Test fun patchSendsOnlyTheChangedPreference() {
        assertEquals("""{"notify_assigned":false}""", RemioJson.encodeToString(Prefs.serializer(), Prefs(notifyAssigned = false)))
        assertEquals("""{"all_day_time":"08:30"}""", RemioJson.encodeToString(Prefs.serializer(), Prefs(allDayTime = "08:30")))
    }
}
