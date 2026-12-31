package dittotrace.painting

import dittotrace.model.Layer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShowingTest {
    @Test
    fun turnedOverTheOtherPrintIsShown() {
        val back = Showing().turnedOver()
        assertTrue(Layer.FRONT_SILK in back.hidden && Layer.BACK_SILK !in back.hidden)
        assertEquals(Showing.AT_FIRST, back.turnedOver().hidden)
    }

    @Test
    fun hiddenCopperStaysHidden() = assertTrue(Layer.FRONT_COPPER in Showing(hidden = setOf(Layer.FRONT_COPPER)).turnedOver().hidden)

    @Test
    fun onlyTheOuterCopperOfTheOtherSideIsFainter() {
        val front = Showing(otherCopper = 40)
        assertEquals(listOf(100, 100, 40), copperLayers(3).map(front::strengthOf))
        assertEquals(listOf(40, 100, 100), copperLayers(3).map(front.turnedOver()::strengthOf))
        assertTrue(front.shows(Layer.BACK_COPPER) && !front.copy(otherCopper = 0).shows(Layer.BACK_COPPER))
    }
}
