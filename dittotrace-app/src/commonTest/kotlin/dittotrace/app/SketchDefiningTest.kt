package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Kind
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.drawing.Graphic
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import dittotrace.solver.Way
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val MM = 1_000_000

class SketchDefiningTest {
    private fun mm(x: Int, y: Int) = Point(x * MM, y * MM)

    private fun shape(figure: Figure) = BoardShape(Uuid.random(), Graphic(figure), Layer.EDGE_CUTS)

    /** A rectangle of 30 by 20 mm whose first corner is 5 mm right of the origin and 5 mm above it. */
    private fun rectangle(): Pair<Board, Set<Uuid>> {
        val corners = listOf(mm(5, -5), mm(35, -25))
        val lines = SketchKind.RECTANGLE.figures(corners).map(::shape)
        val board = Board().withSketched(SketchKind.RECTANGLE, lines, corners.map { Caught(it) }, Typed())
        return board to lines.mapTo(LinkedHashSet()) { it.id }
    }

    @Test
    fun aRectangleIsFullyDefinedWhereItIs() {
        val (board, ids) = rectangle()
        val before = SketchScene(board, ids)
        assertEquals("4 free", before.freedomWords())
        assertEquals("Encloses one region", before.regionWords())
        val defined = board.fullyDefined(ids)
        val after = SketchScene(defined, ids)
        assertEquals("Fully defined", after.freedomWords())
        assertEquals(before.points.map { it.at }.toSet(), after.points.map { it.at }.toSet())
        assertTrue(after.ties.map { it.kind }.containsAll(listOf(Kind.HORIZONTAL_DISTANCE, Kind.VERTICAL_DISTANCE)))
        assertEquals(emptyList(), after.free)
        assertSame(defined, defined.fullyDefined(ids))
    }

    @Test
    fun aCircleIsHeldByItsCentreAndItsRadius() {
        val circle = shape(Figure.Circle(mm(3, 4), 2 * MM))
        val defined = Board().withShapes(circle).fullyDefined(setOf(circle.id))
        val scene = SketchScene(defined, setOf(circle.id))
        assertEquals(0, scene.freedom)
        val words = scene.ties.map(SketchNames(scene)::constraint)
        assertTrue("3 mm across from the origin to point at 3, -4 mm" in words, "$words")
        assertEquals(listOf("Across", "Up", "Radius"), scene.sizes().map { it.word })
    }

    @Test
    fun theOriginCanBeHeldTo() {
        val line = shape(Figure.Segment(mm(3, 4), mm(10, 4)))
        val scene = SketchScene(Board().withShapes(line), setOf(line.id))
        val start = Constraint.Member(line.id, Constraint.Anchor.START)
        val picked = Picked(scene, listOf(SketchPick.End(start), SketchPick.Origin))
        assertEquals(5.0 * MM, Hold.DIMENSION.on(picked).single().value)
        val held = SketchScene(scene.board.holding(Hold.COINCIDENT.on(picked)), setOf(line.id))
        assertEquals(scene.board.origin, held.placeOf(start))
        assertEquals("Coincident", Hold.entries.find { it.sign == held.marks.single().kind }?.title)
        assertEquals(emptyList(), Hold.FIXED.on(Picked(scene, listOf(SketchPick.Origin))))
    }

    @Test
    fun waysAreSaidAsOnTheDrawing() {
        assertEquals("slides left and right", motionWords(listOf(Way(-1.0, 0.0))))
        assertEquals("slides up and down", motionWords(listOf(Way(0.0, 1.0))))
        assertEquals("slides along a line at 45\u00b0", motionWords(listOf(Way(1.0, -1.0))))
        assertEquals("moves anywhere", motionWords(listOf(Way(1.0, 0.0), Way(0.0, 1.0))))
    }

    private fun Board.withShapes(vararg shapes: BoardShape): Board = edited { shapes.forEach { add(it) } }
}
