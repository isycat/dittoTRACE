package dittotrace.app

import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals

class WheelTest {
    @Test
    fun oneEventNeverJumpsThroughTheWholeRange() {
        assertEquals(exp(0.12), closerBy(-1f), 1e-6)
        assertEquals(1.0, closerBy(3f) * closerBy(-3f), 1e-9)
        assertEquals(closerBy(-5f), closerBy(-100f))
    }
}
