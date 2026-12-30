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
        assertTrue(sketcher.puller.lift(from, if (whole == null) shapes else emptyList(), setOfNotNull(whole?.id)))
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
        assertTrue(!paper.isPutAway)
        assertTrue(!sketcher.isBegun, "The last one ends on the first")
        val lines = shapes.map { it.figure as Figure.Segment }
        lines.zipWithNext { a, b -> assertNear(a.end, b.start) }
        assertNear(lines.first().start, lines.last().end)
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
        val (near, wide) = (shapes.first().figure as Figure.Segment).run { start to end }
        pull(from, from + Point(10 * MM, 0), whole = side)
        val lines = shapes.map { it.figure as Figure.Segment }
        assertNear(wide + Point(10 * MM, 0), lines[0].end)
        assertNear(near, lines[0].start)
        assertNear(lines[1].end, lines[2].start)
    }

    @Test
    fun typedSizesAreKept() {
        sketcher.take(SketchKind.LINE)
        sketcher.press(mm(0.0, 0.0))
        sketcher.pointer = mm(7.0, 3.0)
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
        sketcher.pointer = mm(-20.0, 10.0)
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
        sketcher.pointer = mm(8.0, 0.0)
        sketcher.type(0, 10.0)
        sketcher.apply()
        sketcher.pointer = mm(5.0, 1.0)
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
        assertEquals(dimension.id, sketcher.measure.asked)
        sketcher.measure.answer(60.0)
        assertNull(sketcher.measure.asked)
        val lines = shapes.map { it.figure as Figure.Segment }
        assertEquals(60.0 * MM, lines[0].start.distance(lines[0].end), 2_000.0)
        assertEquals(60.0 * MM, lines[2].start.distance(lines[2].end), 4_000.0)
        assertTrue(sketcher.measure.ask(dimension.id), "It can be typed again")
    }

    @Test
    fun aDimensionOfACircleIsItsRadius() {
        draw(SketchKind.CIRCLE, listOf(mm(0.0, 0.0), mm(5.0, 0.0)))
        draw(SketchKind.DIMENSION, listOf(mm(0.0, 5.1), mm(3.0, 12.0)))
        assertIs<Dimension.Radial>(paper.board.all<Dimension>().single().kind)
        sketcher.measure.answer(7.5)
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
        assertTrue(!sketcher.puller.lift(mm(0.0, 0.0), shapes, setOf(shape.id)))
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

    @Test
    fun linesEndOnAnEdge() {
        fourLines()
        draw(SketchKind.LINE, listOf(mm(10.0, 40.0), mm(12.0, 20.2)))
        assertTrue(!sketcher.isBegun)
        assertTrue(Kind.POINT_ON_LINE in ties)
    }

    @Test
    fun aCircleIsAsLargeAsItsTypedRadius() {
        sketcher.take(SketchKind.CIRCLE)
        sketcher.press(mm(0.0, 0.0))
        sketcher.pointer = mm(5.0, 0.0)
        assertEquals("Radius", sketcher.sizes.single().name)
        sketcher.type(0, 7.0)
        sketcher.apply()
        assertEquals(7 * MM, (shapes.single().figure as Figure.Circle).radius)
        assertTrue(paper.isPutAway, "One circle is drawn with it")
        assertTrue(Kind.FIXED_RADIUS in ties)
    }

    @Test
    fun anArcGoesAgainstTheClockAboutItsCentre() {
        sketcher.take(SketchKind.ARC)
        sketcher.press(mm(0.0, 0.0))
        sketcher.pointer = mm(5.0, 0.0)
        sketcher.type(0, 10.0)
        sketcher.press(mm(5.0, 0.0))
        sketcher.press(mm(0.0, -30.0))
        val arc = shapes.single().figure as Figure.Arc
        assertNear(mm(0.0, 0.0), arc.center)
        assertNear(mm(7.071, -7.071), arc.mid)
        assertTrue(Kind.FIXED_RADIUS in ties)
    }

    @Test
    fun aTangentArcGoesOnFromALine() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(20.0, 0.0)))
        assertTrue(sketcher.bends(mm(20.0, 0.0)))
        sketcher.carry(mm(30.0, 10.0))
        sketcher.letGo()
        val arc = shapes.map { it.figure }.filterIsInstance<Figure.Arc>().single()
        assertNear(mm(20.0, 10.0), arc.center)
        assertTrue(Kind.TANGENT in ties)
        assertEquals(SketchKind.LINE, sketcher.kind)
        sketcher.take(SketchKind.TANGENT_ARC)
        assertTrue(sketcher.isBegun, "It goes on from the arc")
        sketcher.drop()
        sketcher.press(mm(50.0, 50.0))
        assertEquals("A tangent arc starts at the end of one line or arc", paper.refusal)
    }

    @Test
    fun aSideIsPulledAnywhereAndACircleByItsEdge() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(30.0, 20.0)))
        pull(mm(30.3, 4.0), mm(34.3, 9.0))
        assertEquals(mm(34.0, 20.0), (shapes.single().figure as Figure.Rectangle).end)
        draw(SketchKind.CIRCLE, listOf(mm(60.0, 0.0), mm(65.0, 0.0)))
        pull(mm(60.0, 5.0), mm(60.0, 8.0))
        val circle = shapes.map { it.figure }.filterIsInstance<Figure.Circle>().single()
        assertEquals(mm(60.0, 0.0), circle.center)
        assertEquals(8.0 * MM, circle.radius.toDouble(), 2_000.0)
    }

    @Test
    fun anOutlineWithoutTiesStaysJoinedWhilePulled() {
        fourLines()
        paper.board = paper.board.edited { paper.board.all<Constraint>().forEach { remove(paper.board.handles.getValue(it.id)) } }
        assertEquals(4, shapes.first().joined(shapes).size)
        val corner = (shapes[1].figure as Figure.Segment).end
        pull(corner, corner + Point(5 * MM, 5 * MM))
        val lines = shapes.map { it.figure as Figure.Segment }
        lines.zipWithNext { a, b -> assertNear(a.end, b.start) }
        assertTrue(ties.isEmpty(), "Only held while pulled")
        draw(SketchKind.DIMENSION, listOf(lines[0].start.halfwayTo(lines[0].end), mm(12.0, -5.0)))
        sketcher.measure.answer(60.0)
        shapes.map { it.figure as Figure.Segment }.zipWithNext { a, b -> assertNear(a.end, b.start) }
    }

    @Test
    fun theEndOfAChainClosesOnItsStart() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(30.0, 1.0), mm(20.0, 20.0), mm(3.0, 9.0)))
        pull(mm(3.0, 9.0), mm(0.3, 0.3))
        val lines = shapes.map { it.figure as Figure.Segment }
        lines.zipWithNext { a, b -> assertNear(a.end, b.start) }
        assertNear(lines[0].start, lines[2].end)
        assertEquals(3, ties.count { it == Constraint.Kind.COINCIDENT })
    }

    @Test
    fun theSizesOfWhatIsDrawnOrChosenShowAndNothingElse() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(30.0, 0.0), mm(30.0, 20.0)))
        assertEquals(setOf(30.0, 20.0), sketcher.shown.sizes.mapTo(HashSet()) { it.value }, "What is drawn now")
        sketcher.take(null)
        assertNull(sketcher.shown.scene, "Nothing is chosen")
        paper.chosen = setOf(shapes.first().id)
        assertEquals(shapes.mapTo(HashSet()) { it.id }, sketcher.shown.scene?.ids, "The chosen line with what is joined to it")
        sketcher.shown.answer(checkNotNull(sketcher.shown.sizes.first { it.value == 30.0 }.key), 40.0)
        assertEquals(40.0, shapes.first().figure.let { it as Figure.Segment }.run { start.distance(end) } / MM, 0.001)
        assertEquals(setOf(shapes.first().id), paper.chosen, "It stays chosen")
        draw(SketchKind.CIRCLE, listOf(mm(60.0, 0.0), mm(65.0, 0.0)))
        sketcher.take(null)
        assertEquals(setOf(shapes.last().id), sketcher.shown.scene?.ids, "What was drawn is chosen")
        paper.chosen = shapes.mapTo(HashSet()) { it.id }
        assertNull(sketcher.shown.scene, "Two drawings")
    }

    @Test
    fun aTypedSizeCanBeASumOfWhichTheResultIsKept() {
        sketcher.take(SketchKind.LINE)
        sketcher.press(mm(0.0, 0.0))
        sketcher.pointer = mm(10.0, 0.0)
        val typing = SizeTyping(sketcher)
        typing.open()
        typing.edit("1in/2")
        assertEquals((12.7 * MM).toInt(), sketcher.next?.at?.x)
        typing.edit("20+")
        assertTrue(typing.isWrong)
        typing.edit("20+4")
        sketcher.apply()
        assertEquals(24.0, sketcher.shown.sizes.single().value)
        assertTrue(paper.board.all<Constraint>().all { it.properties.isEmpty() })
    }

    @Test
    fun aTypedAngleSlantsTheLineAndIsNotHeld() {
        sketcher.take(SketchKind.LINE)
        sketcher.press(mm(0.0, 0.0))
        sketcher.pointer = mm(10.0, -1.0)
        sketcher.typeAll(mapOf(0 to 24.0, 1 to 1.0))
        sketcher.apply()
        val line = shapes.single().figure as Figure.Segment
        assertTrue(line.end.y < 0, "It is not levelled")
        assertEquals(listOf(Constraint.Kind.FIXED_LENGTH), ties)
    }

    @Test
    fun constructionLinesCanBeHadBack() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(30.0, 0.0)))
        val line = shapes.single()
        val made = paper.board.withConstruction(setOf(line.id))
        assertEquals(Layer.COMMENTS, made.all<BoardShape>().single().layer)
        assertEquals(line, made.withConstruction(setOf(line.id)).all<BoardShape>().single())
    }

    private companion object {
        const val MM = 1_000_000
    }
}
