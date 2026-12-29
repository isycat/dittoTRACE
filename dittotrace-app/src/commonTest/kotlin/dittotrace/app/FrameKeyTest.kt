package dittotrace.app

import dittotrace.app.DesignDocument.Side
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.painting.FlatEye
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FrameKeyTest {
    private val document = SmallDesign.document()
    private val sight = document.sight

    /** What F does now, which is the first that can be done. */
    private fun List<KeyAction>.ofF() = first { KeyChord(KeyCodes.F) in it.defaults && it.enabled() }

    private fun FlatSight.show(all: Box, units: Double) {
        framing = { FlatEye.around(it ?: all, 800, 600, units = units) }
        eye = FlatEye(0.0, 0.0, 1.0, units = units)
    }

    private fun open() {
        val open = OpenBoard.of(document.project, checkNotNull(document.board))
        document.take(open, document.project)
        document.side = Side.BOARD
        sight.show(open.view.box, FlatEye.BOARD_UNITS)
    }

    @Test
    fun fShowsWhatIsChosenAndElseTheBoard() {
        open()
        document.keyActions.ofF().run()
        val all = checkNotNull(sight.eye)
        assertEquals(20.0, all.x, 0.1)
        assertTrue(document.tools.choice.pointAt(Point(SmallDesign.LEFT, SmallDesign.MIDDLE), 100_000))
        document.keyActions.ofF().run()
        val chosen = checkNotNull(sight.eye)
        assertEquals(10.0, chosen.x, 0.1)
        assertTrue(chosen.scale < all.scale)
    }

    @Test
    fun fStillFinishesWhatIsDrawn() {
        open()
        assertEquals(document.frameKey.action, document.keyActions.ofF())
        document.tools.take(PutKind.COPPER)
        assertEquals(document.frameKey.action, document.keyActions.ofF())
        listOf(12 to 2, 18 to 2, 18 to 8).forEach { (x, y) ->
            document.tools.press(Point(x * 1_000_000, y * 1_000_000), Pressing(adds = false, next = false))
        }
        assertEquals("Finish this track", document.keyActions.ofF().title)
    }

    @Test
    fun itRestsWhereTheBoardIsSeenInSpace() {
        open()
        document.side = Side.SOLID
        assertFalse(document.frameKey.action.enabled())
    }

    @Test
    fun aPointComesIntoTheMiddleAsLargeAsItIs() {
        sight.show(Box(0, 0, 1, 1), FlatEye.BOARD_UNITS)
        sight.frame(Box(5_000_000, 6_000_000, 5_000_000, 6_000_000))
        assertEquals(FlatEye(5.0, 6.0, 1.0), sight.eye)
    }

    @Test
    fun fShowsWhatIsChosenOfAPart() {
        val design = DesignType.untitled()
        val part = PartDocument(design, NewInSymbol.part(LibraryId("x", "Chip")), design.home, null)
        val tools = part.tools
        tools.take(SymbolPen.PIN)
        tools.press(Point(-10 * PITCH, 0), Pressing(adds = false, next = false))
        tools.putAway()
        tools.chosen = setOf(part.symbol.items.indexOf(part.symbol.pins.single()))
        tools.sight.show(Box(0, 0, 100 * PITCH, 100 * PITCH), FlatEye.SHEET_UNITS)
        part.keyActions.ofF().run()
        assertTrue(checkNotNull(tools.sight.eye).x < 0)
        tools.chosen = emptySet()
        part.keyActions.ofF().run()
        assertEquals(50 * PITCH / FlatEye.SHEET_UNITS, checkNotNull(tools.sight.eye).x, 0.01)
    }
}
