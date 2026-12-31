package dittotrace.painting

import dittotrace.board.files.readBoard
import dittotrace.board.view.BoardTexts
import dittotrace.board.view.BoardView
import dittotrace.model.Layer
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PartsOnBoardTest {
    private fun part(at: Int, drawn: String) = """
        (footprint "a:b" (layer "B.Cu") (at $at 10)
            (property "Reference" "S$at" (at 0 3 0) (layer "B.Fab") (effects (font (size 1 1)) (justify mirror)))
            (pad "" np_thru_hole circle (at 0 0) (size 2 2) (drill 2) (layers "*.Cu" "*.Mask"))
            (pad "1" thru_hole circle (at 4 0) (size 2 2) (drill 1) (layers "*.Cu" "*.Mask"))
            $drawn)"""

    private fun line(layer: String) = """(fp_line (start -2 -2) (end 2 -2) (stroke (width 0.1) (type solid)) (layer "$layer"))"""

    private val edge = """(gr_rect (start 0 0) (end 40 20) (stroke (width 0.1) (type solid)) (fill none) (layer "Edge.Cuts"))"""

    private fun viewOf(vararg things: String): BoardView {
        val text = """(kicad_pcb (version 20240108) (generator "pcbnew") (layers (0 "F.Cu" signal) (31 "B.Cu" signal)
            (40 "Dwgs.User" user) (44 "Edge.Cuts" user) (46 "B.CrtYd" user) (48 "B.Fab" user)) ${things.joinToString("")})"""
        return BoardView(BoardTexts(readBoard(text.encodeToByteArray()).value, NoSurroundings))
    }

    private fun colourOf(corner: List<Float>): Rgb =
        corner.subList(COLOUR, COLOUR + 3).fold(0) { all, part -> (all shl 8) + (part * 255).roundToInt() }

    private fun FlatMesh.colours(): Set<Rgb> = corners().toList().chunked(NUMBERS).mapTo(HashSet(), ::colourOf)

    private fun track(y: Int, layer: String) = """(segment (start 2 $y) (end 8 $y) (width 1) (layer "$layer") (net 0))"""

    @Test
    fun copperOfTheOtherSideIsFainterButWhatIsChosenIsNot() {
        val painting = BoardPainting(viewOf(track(5, "F.Cu"), track(8, "B.Cu"), track(11, "B.Cu")))
        val back = LayerColours()[Layer.BACK_COPPER]
        val showing = Showing(otherCopper = 40)
        assertTrue(back in painting.triangles(Showing()).colours())
        assertTrue(showing.colourOf(Layer.BACK_COPPER) in painting.triangles(showing).colours())
        assertTrue(LayerColours()[Layer.BACK_COPPER] in painting.triangles(showing.turnedOver()).colours())

        val chosen = setOf(2)
        // Dimmed to 45 hundredths, it stays at its 40.
        assertTrue(showing.colourOf(Layer.BACK_COPPER) in painting.triangles(showing, chosen).colours())
        val without = painting.triangles(showing.copy(otherCopper = 0, dims = false), chosen).colours()
        val front = LayerColours()[Layer.FRONT_COPPER]
        assertEquals(setOf(front, SheetColours.CHOSEN), without)
    }

    @Test
    fun whatIsUnderAnOpenMaskShinesThrough() {
        val mesh = BoardPainting(viewOf(part(10, ""))).triangles(Showing(hidden = emptySet()))
        val mask = mesh.corners().toList().chunked(NUMBERS).filter { colourOf(it) == 0xC74A9B }
        assertEquals(setOf(0.7f), mask.mapTo(HashSet()) { it.last() })
    }

    @Test
    fun aPartIsShownByItsBodyAndNeverByItsRoom() {
        val view = viewOf(part(10, line("B.Fab") + line("B.CrtYd")), part(20, line("B.CrtYd") + line("Dwgs.User")))
        assertEquals(listOf(Layer.BACK_FABRICATION), view.bodies(PartSide.BACK).flatMap { it.layers })
        assertTrue(view.bodies(PartSide.FRONT).isEmpty())
        val room = LayerColours()[Layer.BACK_COURTYARD]
        assertTrue(room !in BoardPainting(view).triangles(Showing()).colours())
        assertTrue(room in BoardPainting(view).triangles(Showing(hiddenTypes = emptySet())).colours())
    }

    @Test
    fun aHiddenTypeIsNotDrawnButForWhatIsChosenOrKept() {
        val painting = BoardPainting(viewOf(track(5, "F.Cu"), part(10, line("B.Fab")), line("Dwgs.User").replace("fp_line", "gr_line")))
        val all = painting.triangles(Showing()).colours()
        val colours = LayerColours()
        fun lost(type: BoardType, kept: Kept = Kept.NOTHING) =
            all - painting.triangles(Showing(hiddenTypes = setOf(BoardType.COURTYARDS, type), kept = kept)).colours()
        val track = BoardPainting(viewOf(track(5, "F.Cu")))
        assertTrue(track.triangles(Showing(hiddenTypes = setOf(BoardType.TRACKS))).corners().isEmpty())
        assertTrue(lost(BoardType.PADS).containsAll(listOf(LayerColours.HOLE, LayerColours.RIM, LayerColours.RING)))
        assertEquals(setOf(LayerColours.FAR_BODY), lost(BoardType.PART_OUTLINES))
        assertEquals(setOf(LayerColours.FAR_NAME), lost(BoardType.PART_NAMES))
        assertEquals(setOf(colours[Layer.DRAWINGS]), lost(BoardType.DRAWINGS))
        for (type in listOf(BoardType.TRACKS, BoardType.PADS, BoardType.PART_OUTLINES)) {
            assertTrue(lost(type, Kept(handles = setOf(0, 1, 2, 3))).isEmpty(), "$type")
        }
    }

    @Test
    fun partsOfTheOtherSideAreSeenWithTheirNames() {
        val colours = BoardPainting(viewOf(part(10, line("B.Fab")))).triangles(Showing()).colours()
        assertTrue(LayerColours.FAR_BODY in colours && LayerColours.FAR_NAME in colours)
        assertTrue(
            LayerColours.FAR_NAME !in
                BoardPainting(viewOf(part(10, ""))).triangles(Showing(hiddenTypes = setOf(BoardType.PART_NAMES))).colours(),
        )
    }

    @Test
    fun whatIsDrawnInPartsForNotesIsShownOnlyWhenAskedFor() {
        val painting = BoardPainting(viewOf(part(10, line("Dwgs.User"))))
        val notes = LayerColours()[Layer.DRAWINGS]
        assertTrue(notes !in painting.triangles(Showing()).colours())
        assertTrue(notes in painting.triangles(Showing(hasPartNotes = true)).colours())
        assertTrue(notes in BoardPainting(viewOf(line("Dwgs.User").replace("fp_line", "gr_line"))).triangles(Showing()).colours())
    }

    @Test
    fun holesHaveADarkGroundAndCopperOnlyWherePlated() {
        val colours = BoardPainting(viewOf(part(10, ""))).triangles(Showing()).colours()
        assertTrue(listOf(LayerColours.HOLE, LayerColours.RIM, LayerColours.RING).all { it in colours })
    }

    @Test
    fun anOpenMaskHidesNoHole() {
        val mesh = BoardPainting(viewOf(part(10, ""))).triangles(Showing(hidden = emptySet()))
        val order = mesh.corners().toList().chunked(NUMBERS).map(::colourOf)
        assertTrue(order.lastIndexOf(LayerColours()[Layer.FRONT_MASK]) < order.indexOf(LayerColours.HOLE))
    }

    @Test
    fun theBoardItselfIsSeenOnlyWithAClosedEdge() {
        val part = part(10, line("B.Fab"))
        val open = BoardPainting(viewOf(part)).triangles(Showing()).colours()
        val closed = BoardPainting(viewOf(part, edge)).triangles(Showing()).colours()
        assertEquals(setOf(0x17171E, LayerColours()[Layer.EDGE_CUTS]), closed - open)
    }

    private companion object {
        const val NUMBERS = 7
        const val COLOUR = 3
    }
}
