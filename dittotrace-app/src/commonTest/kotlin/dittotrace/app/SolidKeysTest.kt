package dittotrace.app

import androidx.compose.ui.input.pointer.PointerButtons
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Vec3
import dittotrace.app.DesignDocument.Side
import toolkit.appshell.keys.KeyAction
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SolidKeysTest {
    private val document = SmallDesign.document(SmallDesign.board(WITH_A_BODY))
    private val sight = document.solidSight
    private val eye get() = checkNotNull(sight.eye)

    private fun key(keys: String): KeyAction = document.solidKeys.actions.single { it.defaults.single().text() == keys }

    @BeforeTest
    fun open() {
        val open = OpenBoard.of(document.project, checkNotNull(document.board))
        document.take(open, document.project)
        document.side = Side.SOLID
        sight.painting = open.solid
        sight.eye = SolidEye.around(open.solid.width, open.solid.depth, 800, 600)
    }

    @Test
    fun theyAreThoseOfTheOtherPrograms() {
        assertEquals(listOf("F", "Num 1", "Num 3", "Num 7", "Num 5"), document.solidKeys.actions.map { it.defaults.single().text() })
        assertTrue(document.keyActions.map { it.id }.containsAll(document.solidKeys.actions.map { it.id }))
    }

    @Test
    fun theNumberPadLooksFromTheSides() {
        for ((keys, side) in listOf("Num 1" to Vec3.Z, "Num 3" to Vec3.X, "Num 7" to Vec3.Y)) {
            key(keys).run()
            assertTrue((eye.turn.facing + side).length < 1e-9)
        }
        key("Num 5").run()
        assertTrue(eye.isOrthographic)
        key("Num 5").run()
        assertFalse(eye.isOrthographic)
    }

    @Test
    fun fShowsWhatIsChosenAndElseTheBoard() {
        val turn = eye.turn
        key("F").run()
        val all = eye
        assertEquals(turn, all.turn)
        assertEquals(0.0, all.middle.x, 1e-9)
        document.tools.choice.choose(setOf(checkNotNull(sight.painting).parts.first().handle))
        key("F").run()
        assertTrue(eye.distance < all.distance)
        assertEquals(10.0, eye.middle.x, 0.1)
    }

    @Test
    fun theyRestWhereNoBoardIsSeenInSpace() {
        assertTrue(document.solidKeys.actions.all { it.enabled() })
        document.side = Side.BOARD
        assertTrue(document.solidKeys.actions.none { it.enabled() })
    }

    @Test
    fun theMenuNamesTheKeys() {
        val items = document.solidKeys.menu(sight).filterIsInstance<MenuItem>()
        assertEquals(listOf("Reset view" to "F", "Look from" to "", "Orthographic" to "Num 5"), items.map { it.text to it.keys })
    }

    @Test
    fun theButtonsTurnAndMoveAsInTheOtherPrograms() {
        assertEquals(EyeDrag.TURNS, lookOf(PointerButtons(isPrimaryPressed = true), isShift = false))
        assertEquals(EyeDrag.TURNS, lookOf(PointerButtons(isTertiaryPressed = true), isShift = false))
        assertEquals(EyeDrag.MOVES, lookOf(PointerButtons(isTertiaryPressed = true), isShift = true))
        assertEquals(EyeDrag.MOVES, lookOf(PointerButtons(isSecondaryPressed = true), isShift = false))
        assertNull(lookOf(PointerButtons(), isShift = false))
    }

    private companion object {
        const val ID = "22222222-2222-4222-8222-22222222222"

        /** A board of 40 by 20 mm with one part, 4 by 3 mm. */
        const val WITH_A_BODY = """(kicad_pcb (version 20241229) (generator "pcbnew") (general (thickness 1.6)) (paper "A4")
            (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (25 "Edge.Cuts" user) (31 "F.CrtYd" user) (35 "F.Fab" user))
            (setup (pad_to_mask_clearance 0)) (net 0 "")
            (footprint "R1" (layer "F.Cu") (uuid "${ID}1") (at 30 10)
                (fp_rect (start -2 -1.5) (end 2 1.5) (stroke (width 0.05) (type default)) (fill none) (layer "F.CrtYd") (uuid "${ID}2"))
                (fp_rect (start -2 -1.5) (end 2 1.5) (stroke (width 0.05) (type default)) (fill none) (layer "F.Fab") (uuid "${ID}3"))
                (pad "1" smd rect (at -1 0) (size 1 1) (layers "F.Cu") (uuid "${ID}4"))
                (pad "2" smd rect (at 1 0) (size 1 1) (layers "F.Cu") (uuid "${ID}5")))
            (gr_rect (start 0 0) (end 40 20) (stroke (width 0.1) (type default)) (fill none) (layer "Edge.Cuts") (uuid "${ID}6"))
        )"""
    }
}
