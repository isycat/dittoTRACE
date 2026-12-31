package dittotrace.app

import dittotrace.app.DesignDocument.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SmallViewTest {
    private val small = SmallView().also { it.mainAfter(Side.BOARD) }

    @Test
    fun itShowsAnotherSideThanTheMainView() {
        assertEquals(Side.SCHEMATIC, small.shownBeside(Side.BOARD))
        assertNull(small.mainAfter(Side.SCHEMATIC))
        assertEquals(Side.BOARD, small.shownBeside(Side.SCHEMATIC))
        small.place.tab = Side.SOLID.ordinal
        assertNull(small.mainAfter(Side.SCHEMATIC))
        assertEquals(Side.SOLID, small.shownBeside(Side.SCHEMATIC))
    }

    @Test
    fun theTwoViewsChangePlaces() {
        small.place.swapped = true
        assertEquals(Side.SCHEMATIC, small.mainAfter(Side.BOARD))
        assertNull(small.mainAfter(Side.SCHEMATIC))
        assertEquals(Side.BOARD, small.shownBeside(Side.SCHEMATIC))
    }

    @Test
    fun theTabOfTheMainViewChangesPlacesToo() {
        small.place.tab = Side.BOARD.ordinal
        assertEquals(Side.SCHEMATIC, small.mainAfter(Side.BOARD))
        assertEquals(Side.BOARD.ordinal, small.place.tab)
    }
}
