package dittotrace.painting

import dittotrace.board.Track
import dittotrace.board.files.readBoard
import dittotrace.board.view.BoardTexts
import dittotrace.board.view.BoardView
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.PolygonSet
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoardPaintingTest {
    private val board = readBoard(
        """(kicad_pcb (version 20240108) (generator "pcbnew") (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
            (segment (start 10 10) (end 20 10) (width 0.25) (layer "F.Cu") (net 0))
            (segment (start 10 20) (end 30 20) (width 0.25) (layer "F.Cu") (net 0))
            (via (at 20 10) (size 0.8) (drill 0.4) (layers "F.Cu" "B.Cu") (net 0)))
        """.encodeToByteArray(),
    ).value
    private val view = BoardView(BoardTexts(board, NoSurroundings))
    private val painting = BoardPainting(view).ready()

    @Test
    fun afterAnEditOnlyWhatChangedDiffers() {
        var gone = -1
        board.items.forEach { handle, item -> if (item is Track) gone = handle }
        val later = view.of(board.edited { remove(gone) })
        val after = BoardPainting(later, painting).triangles(Showing()).corners()
        assertContentEquals(painting.triangles(Showing(), gone = setOf(gone)).corners(), after)
        assertTrue(after.size < painting.triangles(Showing()).corners().size)
    }

    @Test
    fun thinTracksGetAsWideAsAPixelAndWideThingsStay() {
        val mesh = painting.triangles(Showing())
        assertEquals(0f, mesh.leastWidth(0.1))
        assertContentEquals(mesh.corners(), mesh.corners(0.1f))
        assertTrue(mesh.leastWidth(1.0) >= 1f)

        // The corners between the tracks' ends, where only their sides are.
        fun width(least: Float) = mesh.corners(least).toList().chunked(7).filter { it[1] + painting.fromY > 15 }.let { corners ->
            corners.maxOf { it[1] } - corners.minOf { it[1] }
        }
        assertEquals(0.25f, width(0f), 0.01f)
        assertEquals(1f, width(1f), 0.03f)
    }

    @Test
    fun theBoardThatIsCarriedLooksAsItDoesAtRest() {
        val square = PolygonSet(Box(0, 0, 10_000_000, 10_000_000))
        val corners = painting.face(square, Point(5_000_000, 0), LayerColours()).corners().toList().chunked(7)
        assertEquals(15f, corners.maxOf { it[0] } + painting.fromX.toFloat(), 0.001f)
        assertEquals(setOf(0x17, 0x17, 0x1E).map { it / 255f }.toSet(), corners.flatMap { it.subList(3, 6) }.toSet())
    }

    @Test
    fun netsThatAreLookedAtKeepTheirColoursWhileTheRestIsDimmed() {
        val two = readBoard(
            """(kicad_pcb (version 20240108) (generator "pcbnew") (layers (0 "F.Cu" signal) (31 "B.Cu" signal)) (net 1 "A") (net 2 "B")
                (segment (start 10 10) (end 20 10) (width 0.25) (layer "F.Cu") (net 1))
                (segment (start 10 20) (end 30 20) (width 0.25) (layer "F.Cu") (net 2)))
            """.encodeToByteArray(),
        ).value
        val painting = BoardPainting(BoardView(BoardTexts(two, NoSurroundings))).ready()
        fun colours(clear: Set<Int>) = painting.triangles(Showing(), clear = clear).corners().toList().chunked(7)
            .groupBy({ it[1] + painting.fromY > 15 }) { it.subList(3, 6) }.mapValues { it.value.toSet() }
        val plain = colours(emptySet())
        val clear = colours(setOf(two.nets.find("A")!!))
        assertTrue(clear.getValue(false).containsAll(plain.getValue(false)))
        assertTrue(plain.getValue(true).none { it in clear.getValue(true) })
    }

    @Test
    fun theRingOfABareHoleStaysToBeSeen() {
        val bare = readBoard(
            """(kicad_pcb (version 20240108) (generator "pcbnew") (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
                (footprint "a:b" (layer "F.Cu") (at 10 10)
                    (pad "" np_thru_hole circle (at 0 0) (size 4 4) (drill 4) (layers "*.Mask"))))
            """.encodeToByteArray(),
        ).value
        val mesh = BoardPainting(BoardView(BoardTexts(bare, NoSurroundings))).triangles(Showing())

        fun widths(least: Float) = mesh.corners(least).toList().chunked(7).groupBy { it.drop(3) }.values.map { corners ->
            corners.maxOf { it[0] } - corners.minOf { it[0] }
        }.sorted()
        assertEquals(4.1f, widths(0f).last(), 0.03f)
        assertEquals(4.0f, widths(1f).first(), 0.03f)
        assertEquals(6.0f, widths(1f).last(), 0.05f)
    }

    @Test
    fun theGroundIsWhatIsClosedWithoutItsCutOuts() {
        fun lines(vararg ends: Pair<Int, Int>) = ends.toList().zipWithNext { (x, y), (u, v) ->
            """(gr_line (start $x $y) (end $u $v) (stroke (width 0.1) (type solid)) (layer "Edge.Cuts"))"""
        }.joinToString("")

        fun area(shapes: String) = readBoard(
            """(kicad_pcb (version 20240108) (generator "pcbnew") (layers (0 "F.Cu" signal) (31 "B.Cu" signal) (44 "Edge.Cuts" user)) $shapes)"""
                .encodeToByteArray(),
        ).value.ground().area / 1e12
        val outline = lines(0 to 0, 30 to 0, 30 to 20, 0 to 20, 0 to 0)
        val cutOut = lines(5 to 5, 10 to 5, 10 to 10, 5 to 10, 5 to 5)
        assertEquals(600.0, area(outline), 0.1)
        assertEquals(575.0, area(outline + cutOut + lines(40 to 0, 50 to 0)), 0.1)
        assertEquals(0.0, area(lines(0 to 0, 30 to 0, 30 to 20)), 0.1)
    }
}
