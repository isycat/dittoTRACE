package dittotrace.app

import kotlin.test.Test
import kotlin.test.assertEquals

class WheelTest {
    @Test
    fun oneEventNeverJumpsThroughTheWholeRange() {
        assertEquals(1.2, closerBy(-1f), 1e-9)
        assertEquals(1.0, closerBy(3f) * closerBy(-3f), 1e-9)
        assertEquals(closerBy(-5f), closerBy(-100f))
    }
}
