package dittotrace.app

import dittotrace.geometry.Point
import kotlin.test.Test
import kotlin.test.assertEquals

class DragNumberTest {
    @Test
    fun aWayHasSignsAndNoMoreFiguresThanItNeeds() {
        assertEquals("+1.5, \u22120.2 mm", wayInWords(Point(1_500_000, -200_000)))
        assertEquals("+0, +12.005 mm", wayInWords(Point(0, 12_005_400)))
    }
}
