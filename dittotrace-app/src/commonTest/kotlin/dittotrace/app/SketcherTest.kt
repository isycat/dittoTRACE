package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Kind
import dittotrace.board.Dimension
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.drawing.Graphic
import dittotrace.drawing.Stroke
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SketcherTest {
    private class Paper : SketchGround {
        override var board by mutableStateOf(Board())
        val steps = ArrayList<String>()
        var area: List<Point>? = null
        var refusal: String? = null

        /** So that a place is caught from 0.9 mm off. */
        override val pixel = 100_000.0

        override fun isSeen(item: BoardItem) = true

        override fun free(at: Point) = at

        override fun shapeOf(figure: Figure) = BoardShape(Uuid.random(), Graphic(figure, Stroke(50_000)), Layer.EDGE_CUTS)

        override fun keep(name: String, board: Board, chosen: Set<Uuid>) {
            this.board = board
            steps += name
        }

        override fun take(corners: List<Point>) {
            area = corners
        }

        override fun refuse(why: String) {
            refusal = why
        }
    }

    private val paper = Paper()
    private val sketcher = Sketcher(paper)
    private val shapes get() = paper.board.all<BoardShape>()
    private val ties get() = paper.board.all<Constraint>().map { it.kind }

    private fun mm(x: Double, y: Double) = Point((x * MM).toInt(), (y * MM).toInt())

    private fun draw(kind: SketchKind, places: List<Point>) {
        sketcher.take(kind)
        places.forEach(sketcher::press)
    }

    private fun pull(from: Point, to: Point, whole: BoardShape? = null) {
        sketcher.take(null)
        assertTrue(sketcher.lift(from, if (whole == null) shapes else emptyList(), setOfNotNull(whole?.id)))
        sketcher.carry(from.halfwayTo(to))
        sketcher.carry(to)
        sketcher.letGo()
    }

    private fun assertNear(wanted: Point, found: Point) = assertTrue(wanted.distance(found) < 2_000, "$found is not at $wanted")

    /** A rectangle of four lines, each drawn a little askew. */
    private fun fourLines() = draw(
        SketchKind.LINE,
        listOf(mm(0.0, 0.0), mm(40.0, 0.3), mm(40.2, 20.0), mm(0.1, 20.2), mm(0.2, 0.3)),
    )

    @Test
    fun linesGoOnAndCloseAndStayLevelAndJoined() {
        fourLines()
        assertEquals(4, shapes.size)
        assertEquals(4, paper.steps.size, "Each line is a step of its own")
        assertTrue(!sketcher.isBegun, "The last one ends on the first")
        val lines = shapes.map { it.figure as Figure.Segment }
        lines.zipWithNext { a, b -> assertEquals(a.end, b.start) }
        assertEquals(lines.first().start, lines.last().end)
        assertEquals(listOf(4, 2, 2), listOf(Kind.COINCIDENT, Kind.HORIZONTAL, Kind.VERTICAL).map { kind -> ties.count { it == kind } })
    }

    @Test
    fun aCornerThatIsPulledTakesItsNeighboursAlong() {
        fourLines()
        val before = shapes.map { it.figure as Figure.Segment }
        val corner = before[1].end
        pull(corner, Point(corner.x + 10 * MM, corner.y + 5 * MM))
        val after = shapes.map { it.figure as Figure.Segment }
        assertNear(Point(corner.x + 10 * MM, corner.y + 5 * MM), after[1].end)
        after.zipWithNext { a, b -> assertNear(a.end, b.start) }
        for (i in listOf(0, 2)) assertTrue(abs(after[i].start.y - after[i].end.y) < 2_000, "It is still level")
        for (i in listOf(1, 3)) assertTrue(abs(after[i].start.x - after[i].end.x) < 2_000, "It is still upright")
    }

    @Test
    fun aSideThatIsMovedStretchesTheOthers() {
        fourLines()
        val side = shapes[1]
        val from = (side.figure as Figure.Segment).run { start.halfwayTo(end) } + Point(0, 3 * MM)
        pull(from, from + Point(10 * MM, 0), whole = side)
        val lines = shapes.map { it.figure as Figure.Segment }
        assertNear(mm(50.0, 0.0), lines[0].end)
        assertNear(mm(0.0, 0.0), lines[0].start)
        assertNear(lines[1].end, lines[2].start)
    }

    @Test
    fun typedSizesAreKept() {
        sketcher.take(SketchKind.LINE)
        sketcher.press(mm(0.0, 0.0))
        sketcher.hover(mm(7.0, 3.0))
        assertEquals(listOf("Length", "Angle"), sketcher.sizes.map { it.name })
        sketcher.type(0, 25.0)
        sketcher.type(1, 90.0)
        assertEquals(25.0, sketcher.sizes.first().value, 0.001)
        sketcher.apply()
        val line = shapes.single().figure as Figure.Segment
        assertEquals(mm(0.0, -25.0), line.end, "Angles count against the clock, and down is more")
        assertTrue(Kind.FIXED_LENGTH in ties && Kind.VERTICAL in ties)
        assertTrue(sketcher.isBegun, "The next line goes on from there")
        assertTrue(sketcher.typed.isEmpty())
    }

    @Test
    fun aRectangleKeepsOnlyWhatWasTyped() {
        sketcher.take(SketchKind.RECTANGLE)
        sketcher.press(mm(0.0, 0.0))
        sketcher.hover(mm(-20.0, 10.0))
        sketcher.type(0, 30.0)
        sketcher.press(mm(-20.0, 10.0))
        val shape = shapes.single()
        assertEquals(mm(-30.0, 0.0) to mm(0.0, 10.0), (shape.figure as Figure.Rectangle).run { start to end })
        assertEquals(setOf(ShapeTie.WIDTH), paper.board.tiesOf(shape))
        pull(mm(-15.0, 10.0), mm(-15.0, 18.0))
        val box = (shapes.single().figure as Figure.Rectangle).box
        assertEquals(30L * MM to 18L * MM, box.width.toLong() to box.height.toLong())
    }

    @Test
    fun aRectangleFromItsMiddleKeepsIt() {
        draw(SketchKind.MIDDLE_RECTANGLE, listOf(mm(10.0, 10.0), mm(15.0, 13.0)))
        pull(mm(15.0, 13.0), mm(20.0, 15.0))
        assertEquals(mm(0.0, 5.0) to mm(20.0, 15.0), (shapes.single().figure as Figure.Rectangle).run { start to end })
    }

    @Test
    fun aCircleIsCaughtByACorner() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(30.0, 20.0)))
        draw(SketchKind.CIRCLE, listOf(mm(30.3, 20.4), mm(35.0, 20.0)))
        val circle = shapes.map { it.figure }.filterIsInstance<Figure.Circle>().single()
        assertEquals(mm(30.0, 20.0), circle.center)
        assertTrue(Kind.COINCIDENT in ties)
        pull(mm(30.0, 20.0), mm(33.0, 25.0))
        assertNear(mm(33.0, 25.0), shapes.map { it.figure }.filterIsInstance<Figure.Circle>().single().center)
    }

    @Test
    fun aSlotIsAsLongAndWideAsTyped() {
        sketcher.take(SketchKind.SLOT)
        sketcher.press(mm(0.0, 0.0))
        sketcher.hover(mm(8.0, 0.1))
        sketcher.type(0, 10.0)
        sketcher.apply()
        sketcher.hover(mm(5.0, 1.0))
        sketcher.type(0, 4.0)
        sketcher.apply()
        assertEquals(4, shapes.size)
        assertTrue(shapes.map { it.figure }.filterIsInstance<Figure.Arc>().all { abs(it.radius - 2 * MM) < 10 })
        assertEquals(4, ties.count { it == Kind.COINCIDENT })
        val end = shapes.first { it.figure is Figure.Arc }
        assertTrue(Kind.FIXED_RADIUS in ties && Kind.FIXED_LENGTH in ties)
        val tip = (end.figure as Figure.Arc).mid
        assertNear(mm(-2.0, 0.0), tip)
    }

    @Test
    fun aDimensionDrivesWhatItMeasures() {
        fourLines()
        val width = (shapes.first().figure as Figure.Segment).run { end.x - start.x }
        draw(SketchKind.DIMENSION, listOf(mm(12.0, 0.1), mm(12.0, -5.0)))
        val dimension = paper.board.all<Dimension>().single()
        assertEquals(width, abs(dimension.end.x - dimension.start.x))
        assertEquals(dimension.id, sketcher.asked)
        sketcher.answer(60.0)
        assertNull(sketcher.asked)
        val lines = shapes.map { it.figure as Figure.Segment }
        assertEquals(60.0 * MM, lines[0].start.distance(lines[0].end), 2_000.0)
        assertEquals(60.0 * MM, lines[2].start.distance(lines[2].end), 4_000.0)
        assertTrue(sketcher.ask(dimension.id), "It can be typed again")
    }

    @Test
    fun aDimensionOfACircleIsItsRadius() {
        draw(SketchKind.CIRCLE, listOf(mm(0.0, 0.0), mm(5.0, 0.0)))
        draw(SketchKind.DIMENSION, listOf(mm(0.0, 5.1), mm(3.0, 12.0)))
        assertIs<Dimension.Radial>(paper.board.all<Dimension>().single().kind)
        sketcher.answer(7.5)
        assertEquals(7.5 * MM, (shapes.single().figure as Figure.Circle).radius.toDouble(), 2_000.0)
    }

    @Test
    fun anAreaClosesOnItsFirstCorner() {
        draw(SketchKind.AREA, listOf(mm(0.0, 0.0), mm(20.0, 0.2), mm(20.0, 10.0)))
        assertTrue(sketcher.canFinish)
        sketcher.press(mm(0.3, 0.3))
        assertEquals(listOf(mm(0.0, 0.0), mm(20.0, 0.0), mm(20.0, 10.0)), paper.area)
        assertTrue(paper.steps.isEmpty())
    }

    @Test
    fun whatIsLockedIsNotPulled() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(30.0, 20.0)))
        val shape = shapes.single()
        paper.board = paper.board.edited { set(paper.board.handles.getValue(shape.id), shape.copy(isLocked = true)) }
        sketcher.take(null)
        assertTrue(!sketcher.lift(mm(0.0, 0.0), shapes, setOf(shape.id)))
    }

    @Test
    fun anUndoLetsGoOfTheLinesThatGoOn() {
        val empty = paper.board
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(10.0, 0.0)))
        assertTrue(sketcher.isBegun)
        paper.board = empty
        sketcher.press(mm(10.0, 10.0))
        assertEquals(mm(10.0, 10.0), assertNotNull(sketcher.places.singleOrNull()).at)
        assertTrue(shapes.isEmpty())
    }

    private companion object {
        const val MM = 1_000_000
    }
}
