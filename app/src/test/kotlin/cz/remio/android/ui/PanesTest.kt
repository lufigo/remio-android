package cz.remio.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PanesTest {
    // 714 dp is the unfolded Fold held upright beside its rail
    @Test fun snapsInsideTheLimits() {
        assertEquals(PaneSnap.Width(300f), snapPane(260f, 714f, true))
        assertEquals(PaneSnap.Width(400f), snapPane(400f, 714f, true))
        assertEquals(PaneSnap.Width(454f), snapPane(540f, 714f, true))
    }

    @Test fun closesOrFillsAtTheEdges() {
        assertEquals(PaneSnap.Close, snapPane(249f, 714f, true))
        assertEquals(PaneSnap.Width(300f), snapPane(100f, 714f, false))
        assertEquals(PaneSnap.Full, snapPane(561f, 714f, true))
    }

    @Test fun narrowWindowKeepsThePaneMinimum() {
        assertEquals(PaneSnap.Width(300f), snapPane(330f, 520f, true))
    }
}
