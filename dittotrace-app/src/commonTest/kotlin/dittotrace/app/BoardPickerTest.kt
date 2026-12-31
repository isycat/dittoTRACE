package dittotrace.app

import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.painting.BoardType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What is under the pointer beside a part of a hole, whose value, courtyard and two printed corners lie far from its pad. */
class BoardPickerTest {
    private val document = SmallDesign.document(SmallDesign.board(TEXT)).also {
        it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project)
    }
    private val choice = document.tools.choice

    init {
        document.sight.change(document.sight.showing.copy(hasBodies = false))
    }

    private fun at(x: Double, y: Double) = Point(((MIDDLE + x) * 1_000_000).toInt(), ((MIDDLE + y) * 1_000_000).toInt())

    private fun over(x: Double, y: Double): Int? {
        document.tools.pointing.move(at(x, y), REACH)
        return document.tools.pointing.over
    }

    @Test
    fun whatIsNotDrawnIsNotHit() {
        assertNotNull(over(0.0, 0.0))
        // The value on the assembly layer, the courtyard, and the hidden field.
        listOf(0.0 to 4.2, 2.6 to 4.2, 0.0 to 3.5, 3.5 to 0.0, 0.0 to -7.0).forEach { (x, y) -> assertNull(over(x, y), "$x $y") }
    }

    @Test
    fun aPartIsHitWithinAllThatIsDrawnOfIt() {
        // Between the pad and the printed line at its right.
        val part = assertNotNull(over(0.0, 0.0))
        assertEquals(part, over(1.8, 0.0))
        document.sight.show(listOf(Layer.FRONT_SILK), isShown = false)
        assertNull(over(1.8, 0.0))
        assertEquals(part, over(0.0, 0.0))
    }

    @Test
    fun theShapeOfAPartIsHitWhereItIsDrawn() {
        val part = assertNotNull(over(0.0, 0.0))
        document.sight.change(document.sight.showing.copy(hasBodies = true))
        // It has no lines for assembly, so its print is its shape.
        assertNull(over(3.5, 0.0))
        document.sight.show(BoardType.COURTYARDS, isShown = true)
        assertEquals(part, over(3.5, 0.0))
        assertEquals(part, over(0.0, 3.4))
        assertNull(over(0.0, 4.2))
    }

    @Test
    fun whatIsOfAHiddenTypeIsHitOnlyWhileItIsChosen() {
        val part = assertNotNull(over(0.0, 0.0))
        document.sight.show(listOf(Layer.FRONT_SILK), isShown = false)
        document.sight.show(BoardType.PADS, isShown = false)
        assertNull(over(0.0, 0.0))
        choice.choose(setOf(part))
        assertEquals(part, over(0.0, 0.0))
        choice.choose(emptySet())
        assertNull(over(0.0, 0.0))
    }

    @Test
    fun aToolShowsWhatItDraws() {
        val sight = document.sight
        listOf(BoardType.TRACKS, BoardType.VIAS, BoardType.DRAWINGS).forEach { sight.show(it, isShown = false) }
        sight.show(listOf(Layer.FRONT_COPPER, Layer.BACK_COPPER, Layer.FRONT_SILK), isShown = false)
        document.tools.take(PutKind.TEXT)
        assertEquals(setOf(BoardType.TRACKS, BoardType.VIAS, BoardType.COURTYARDS), sight.showing.hiddenTypes)
        assertTrue(Layer.FRONT_SILK !in sight.showing.hidden && Layer.FRONT_COPPER in sight.showing.hidden)
        document.tools.takeRoute()
        assertEquals(setOf(BoardType.COURTYARDS), sight.showing.hiddenTypes)
        assertTrue(Layer.FRONT_COPPER !in sight.showing.hidden && Layer.BACK_COPPER in sight.showing.hidden)
    }

    @Test
    fun whatLightsUpIsWhereThePointerIs() {
        assertNotNull(over(1.8, 0.0))
        val box = assertNotNull(document.tools.pointing.around.single().box)
        assertTrue(at(1.8, 0.0) in box)
        assertTrue(at(0.0, 3.5) !in box)
        choice.press(at(1.8, 0.0), REACH)
        assertEquals(document.tools.pointing.items, choice.items)
    }

    @Test
    fun aFrameTakesAPartOnlyWhereAllThatIsDrawnOfItIsInside() {
        fun frame(from: Point, to: Point): Int {
            choice.lift(from, REACH)
            choice.carry(to)
            choice.letGo()
            return choice.items.size
        }
        assertEquals(0, frame(at(-1.5, -1.5), at(1.5, 1.5)))
        assertEquals(1, frame(at(-3.0, -3.0), at(3.0, 3.0)))
        assertEquals(1, frame(at(1.5, 1.5), at(-1.5, -1.5)))
        // The value isn't drawn, so touching it takes nothing.
        assertEquals(0, frame(at(1.0, 5.0), at(-1.0, 4.0)))
    }

    private companion object {
        const val MIDDLE = 10
        const val REACH = 100_000
        const val ID = "11111111-1111-4111-8111-1111111110"
        const val TEXT = """(kicad_pcb (version 20241229) (generator "pcbnew") (general (thickness 1.6)) (paper "A4")
        (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (5 "F.SilkS" user) (25 "Edge.Cuts" user) (31 "F.CrtYd" user) (35 "F.Fab" user))
        (setup (pad_to_mask_clearance 0)) (net 0 "")
        (footprint "Hole" (layer "F.Cu") (uuid "${ID}01") (at 10 10)
            (property "Reference" "H1" (at 0 -7 0) (layer "F.SilkS") (hide yes) (uuid "${ID}02")
                (effects (font (size 1 1) (thickness 0.15))))
            (property "Value" "MountingHole" (at 0 4.2 0) (layer "F.Fab") (uuid "${ID}03")
                (effects (font (size 1 1) (thickness 0.15))))
            (fp_line (start -2.2 -1) (end -2.2 1) (stroke (width 0.12) (type solid)) (layer "F.SilkS") (uuid "${ID}04"))
            (fp_line (start 2.2 -1) (end 2.2 1) (stroke (width 0.12) (type solid)) (layer "F.SilkS") (uuid "${ID}05"))
            (fp_circle (center 0 0) (end 3.5 0) (stroke (width 0.05) (type solid)) (fill no) (layer "F.CrtYd") (uuid "${ID}06"))
            (pad "1" smd circle (at 0 0) (size 2 2) (layers "F.Cu") (uuid "${ID}07")))
        (gr_rect (start 0 0) (end 40 20) (stroke (width 0.1) (type default)) (fill none) (layer "Edge.Cuts") (uuid "${ID}08"))
        )"""
    }
}
