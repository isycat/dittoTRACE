package dittotrace.app

import kotlin.test.Test
import kotlin.test.assertEquals

class GridDotsTest {
    @Test
    fun dotsGetFewerFromFarAway() {
        assertEquals(1, coarser(apart = 20.0, least = 16.0))
        assertEquals(2, coarser(apart = 8.0, least = 16.0))
        assertEquals(5, coarser(apart = 4.0, least = 16.0))
        assertEquals(100, coarser(apart = 0.2, least = 16.0))
    }
}
