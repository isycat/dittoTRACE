package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.SketchState
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.BoardSetup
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
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SketcherTest {
    private class Paper : SketchGround {
        override var board by mutableStateOf(Board(setup = BoardSetup(origin = Point(-500 * MM, 0))))
        val steps = ArrayList<String>()
        var area: List<Point>? = null
        var refusal: String? = null
        var isPutAway = false

        /** So that a place is caught from 0.8 mm off. */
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

        override var chosen: Set<Uuid> = emptySet()

        override fun choose(ids: Set<Uuid>) {
            chosen = ids
        }

        override fun refuse(why: String) {
            refusal = why
        }

        override fun putAway() {
            isPutAway = true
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
        assertTrue(sketcher.puller.lift(from, if (whole == null) shapes else emptyList(), setOfNotNull(whole?.id)))
        sketcher.carry(from.halfwayTo(to))
        sketcher.carry(to)
        sketcher.letGo()
    }

    private fun assertNear(wanted: Point, found: Point) = assertTrue(wanted.distance(found) < 2_000, "$found is not at $wanted")

    /** The left, top, right and bottom of what lines there are, in millimetres. */
    private fun sides(): List<Double> {
        val ends = shapes.mapNotNull { it.figure as? Figure.Segment }.flatMap { listOf(it.start, it.end) }
        return listOf(ends.minOf { it.x }, ends.minOf { it.y }, ends.maxOf { it.x }, ends.maxOf { it.y }).map { it.toDouble() / MM }
    }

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
        val line = shapes.single { !it.isConstruction }.figure as Figure.Segment
        assertEquals(mm(0.0, -25.0), line.end, "Angles count against the clock, and down is more")
        assertTrue(Kind.FIXED_LENGTH in ties && Kind.ANGULAR_DIMENSION in ties)
        assertTrue(sketcher.isBegun, "The next line goes on from there")
        assertTrue(sketcher.typed.isEmpty)
    }

    @Test
    fun aRectangleKeepsOnlyWhatWasTyped() {
        sketcher.take(SketchKind.RECTANGLE)
        sketcher.press(mm(0.0, 0.0))
        sketcher.pointer = mm(-20.0, 10.0)
        sketcher.type(0, 30.0)
        sketcher.press(mm(-20.0, 10.0))
        assertEquals(listOf(-30.0, 0.0, 0.0, 10.0), sides())
        assertEquals(
            listOf(4, 2, 2, 1),
            listOf(Kind.COINCIDENT, Kind.HORIZONTAL, Kind.VERTICAL, Kind.FIXED_LENGTH).map { kind ->
                ties.count {
                    it ==
                        kind
                }
            },
        )
        pull(mm(-15.0, 10.0), mm(-15.0, 18.0), shapes[2])
        val (left, top, right, bottom) = sides()
        assertEquals(30.0, right - left, 0.01)
        assertEquals(18.0, bottom - top, 0.01)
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
        val shape = shapes.first()
        paper.board = paper.board.edited { shapes.forEach { set(paper.board.handles.getValue(it.id), it.copy(isLocked = true)) } }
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
        pull(mm(30.3, 4.0), mm(34.3, 4.0), shapes[1])
        assertEquals(34.0, sides()[2], 0.01)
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

    private fun drag(from: Point, to: Point, adds: Boolean = false): Boolean {
        sketcher.take(null)
        if (!sketcher.open.lift(from)) return false
        sketcher.carry(from.halfwayTo(to))
        sketcher.carry(to)
        sketcher.letGo(adds)
        return true
    }

    private fun press(at: Point, adds: Boolean = false, isDouble: Boolean = false) =
        sketcher.open.press(at, Pressing(adds = adds, next = false, isDouble = isDouble))

    @Test
    fun aDragInASketchLeavesWhatIsPicked() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(30.0, 20.0)))
        sketcher.take(null)
        press(mm(15.0, 0.0))
        val picked = sketcher.open.picks.all
        assertEquals(listOf<SketchPick>(SketchPick.Curve(shapes[0].id)), picked)
        assertTrue(drag(mm(30.0, 20.0), mm(40.0, 25.0)))
        assertEquals(listOf(0.0, 0.0, 40.0, 25.0), sides())
        assertEquals(picked, sketcher.open.picks.all)
        assertTrue(drag(mm(40.0, 10.0), mm(35.0, 10.0)))
        assertEquals(35.0, sides()[2], 0.01)
    }

    @Test
    fun aFrameToTheLeftTakesWhatItCrosses() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(30.0, 20.0)))
        assertTrue(drag(mm(20.0, -5.0), mm(35.0, 5.0)))
        assertEquals(1, sketcher.open.picks.all.size, "Only the corner is inside")
        assertTrue(drag(mm(35.0, 5.0), mm(20.0, -5.0)))
        assertEquals(3, sketcher.open.picks.all.size, "Two sides and their corner")
        press(mm(0.0, 10.0), adds = true)
        assertEquals(4, sketcher.open.picks.all.size)
        press(mm(0.0, 10.0), isDouble = true)
        assertEquals(8, sketcher.open.picks.all.size, "All that is connected")
        press(mm(50.0, 10.0), isDouble = true)
        assertNull(sketcher.open.ids, "On nothing it is finished")
    }

    @Test
    fun aPointThatIsDeletedTakesItsCurves() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(30.0, 20.0)))
        sketcher.take(null)
        press(mm(0.0, 0.0))
        sketcher.open.delete()
        assertEquals(2, shapes.size)
        assertTrue(sketcher.open.picks.all.isEmpty())
    }

    @Test
    fun theEndOfAChainClosesOnItsStart() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(30.0, 1.0), mm(20.0, 20.0), mm(3.0, 9.0)))
        assertTrue(drag(mm(3.0, 9.0), mm(0.3, 0.3)))
        val lines = shapes.map { it.figure as Figure.Segment }
        lines.zipWithNext { a, b -> assertNear(a.end, b.start) }
        assertNear(lines[0].start, lines[2].end)
        assertEquals(3, ties.count { it == Constraint.Kind.COINCIDENT })
    }

    private companion object {
        const val MM = 1_000_000
    }

    private fun press(places: List<Point>) = places.forEach { sketcher.open.press(it, Pressing(adds = false, next = false)) }

    /** A rectangle from 0, 0 to 40, 20 mm, with no tool in the hand. */
    private fun rectangle() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(40.0, 20.0)))
        sketcher.take(null)
    }

    private fun size(value: Double) = sketcher.open.sizes.single {
        it.key?.tie != null
    }.let { sketcher.open.answer(checkNotNull(it.key), value) }

    @Test
    fun aDimensionHoldsALineOrTheGapToAnother() {
        rectangle()
        sketcher.open.holding.hold(Hold.DIMENSION)
        press(listOf(mm(20.0, 0.0)))
        assertEquals(1, sketcher.open.picks.all.size, "It waits, as a second line can follow")
        press(listOf(mm(20.0, 20.0)))
        assertEquals(Hold.DIMENSION, sketcher.open.holding.arming, "It waits for the next")
        assertTrue(sketcher.open.picks.all.isEmpty())
        assertEquals("Distance", sketcher.open.sizes.single { it.key?.tie != null }.word)
        size(30.0)
        assertEquals(30.0, sides().let { it[3] - it[1] }, 0.01)
        sketcher.open.letGo()
        assertNull(sketcher.open.holding.arming)
        assertNotNull(sketcher.open.ids)
    }

    @Test
    fun aPressOnNothingHoldsWhatIsPickedOrStops() {
        rectangle()
        sketcher.open.holding.hold(Hold.DIMENSION)
        press(listOf(mm(20.0, 0.0), mm(60.0, 60.0)))
        size(50.0)
        assertEquals(50.0, sides().let { it[2] - it[0] }, 0.01)
        press(listOf(mm(60.0, 60.0)))
        assertNull(sketcher.open.holding.arming)
    }

    @Test
    fun aHoldTakesWhatIsPickedAndOnlyWhatItNeeds() {
        rectangle()
        draw(SketchKind.CIRCLE, listOf(mm(10.0, 10.0), mm(14.0, 10.0)))
        draw(SketchKind.CIRCLE, listOf(mm(30.0, 10.0), mm(33.0, 10.0)))
        sketcher.take(null)
        press(listOf(mm(10.0, 14.0)))
        sketcher.open.holding.hold(Hold.DIMENSION)
        assertNull(sketcher.open.holding.arming, "What is picked is all it takes")
        assertTrue(Kind.FIXED_RADIUS in ties)
        sketcher.open.holding.hold(Hold.EQUAL)
        press(listOf(mm(10.0, 14.0), mm(20.0, 0.0)))
        assertEquals("Equal takes two lines, or two circles or arcs", paper.refusal)
        press(listOf(mm(30.0, 13.0)))
        assertEquals(shapes.mapNotNull { it.figure as? Figure.Circle }.map { it.radius / MM }, listOf(4, 4))
    }

    private fun trim(place: Point) {
        sketcher.take(SketchKind.TRIM)
        paper.isPutAway = false
        sketcher.press(place)
    }

    private fun lengths() = shapes.map { it.figure as Figure.Segment }.map { (it.start.distance(it.end) / MM).roundToInt() }.sorted()

    @Test
    fun aTrimTakesThePieceBetweenTwoCrossings() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(40.0, 0.0)))
        draw(SketchKind.LINE, listOf(mm(10.0, -10.0), mm(10.0, 10.0)))
        draw(SketchKind.LINE, listOf(mm(30.0, -10.0), mm(30.0, 10.0)))
        trim(mm(20.0, 0.2))
        assertEquals(listOf(10, 10, 20, 20), lengths())
        assertTrue(paper.isPutAway, "It is taken for one use")
        assertEquals("Trim", paper.steps.last())
        assertEquals(2, ties.count { it == Constraint.Kind.POINT_ON_LINE }, "The new ends stay on the lines that cut")
        assertEquals(1, ties.count { it == Constraint.Kind.COLLINEAR })
        assertEquals(4, ties.count { it == Constraint.Kind.HORIZONTAL || it == Constraint.Kind.VERTICAL })
    }

    @Test
    fun aTrimAtACornerKeepsTheOthersJoined() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(40.0, 20.0)))
        draw(SketchKind.LINE, listOf(mm(30.0, -10.0), mm(30.0, 10.0)))
        trim(mm(35.0, 0.0))
        assertEquals(listOf(20, 20, 20, 30, 40), lengths())
        assertEquals(3, ties.count { it == Constraint.Kind.COINCIDENT })
        trim(mm(100.0, 0.0))
        assertNotNull(paper.refusal)
        assertTrue(!paper.isPutAway)
    }

    @Test
    fun aTrimmedCircleIsAnArcAboutTheSameCentre() {
        draw(SketchKind.CIRCLE, listOf(mm(0.0, 0.0), mm(10.0, 0.0)))
        draw(SketchKind.LINE, listOf(mm(-20.0, 0.0), mm(20.0, 0.0)))
        trim(mm(0.0, -10.0))
        val arc = shapes.firstNotNullOf { it.figure as? Figure.Arc }
        assertEquals(mm(0.0, 0.0), arc.center)
        assertNear(mm(0.0, 10.0), arc.mid)
        trim(mm(0.0, 10.0))
        assertEquals(1, shapes.size, "Nothing cuts it but at its ends")
    }

    @Test
    fun aDragTrimsAllThatItCrossesInOneStep() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(40.0, 0.0)))
        draw(SketchKind.LINE, listOf(mm(0.0, 5.0), mm(40.0, 5.0)))
        val before = paper.steps.size
        sketcher.take(SketchKind.TRIM)
        assertTrue(sketcher.bends(mm(20.0, -5.0)))
        sketcher.carry(mm(20.0, 10.0))
        assertEquals(2, shapes.size, "Nothing is kept before it is let go")
        sketcher.letGo()
        assertEquals(0, shapes.size)
        assertEquals(before + 1, paper.steps.size)
    }

    @Test
    fun aConstructionLineEnclosesNothingAndCanBeHadBack() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(40.0, 20.0)))
        sketcher.take(null)
        val old = shapes.first()
        assertEquals(1, sketcher.open.scene?.regions?.size)
        sketcher.open.picks.take(listOf(SketchPick.Curve(old.id)))
        sketcher.open.toggleConstruction()
        assertEquals(0, sketcher.open.scene?.regions?.size)
        assertEquals(Layer.COMMENTS, shapes.first { it.id == old.id }.layer)
        sketcher.open.toggleConstruction()
        assertEquals(old, shapes.first { it.id == old.id })
        sketcher.open.picks.take(emptyList())
        sketcher.open.toggleConstruction()
        draw(SketchKind.CIRCLE, listOf(mm(20.0, 10.0), mm(25.0, 10.0)))
        assertTrue(shapes.last().isConstruction)
    }

    @Test
    fun aTypedSizeCanBeASum() {
        sketcher.take(SketchKind.LINE)
        sketcher.press(mm(0.0, 0.0))
        sketcher.pointer = mm(10.0, 0.0)
        val typing = SizeTyping(sketcher)
        typing.open()
        typing.edit("20+4")
        assertEquals(24 * MM, sketcher.next?.at?.x)
        typing.edit("1in/2")
        assertEquals((12.7 * MM).toInt(), sketcher.next?.at?.x)
        typing.edit("20+")
        assertTrue(typing.isWrong)
        typing.edit("20+4")
        sketcher.apply()
        val size = sketcher.open.sizes.single()
        assertEquals("20 mm + 4 mm", size.sum)
        sketcher.open.answer(checkNotNull(size.key), 30.0)
        assertNull(sketcher.open.sizes.single().sum)
    }

    @Test
    fun aTypedAngleIsHeldFromALevelConstructionLine() {
        sketcher.take(SketchKind.LINE)
        sketcher.press(mm(0.0, 0.0))
        sketcher.pointer = mm(10.0, -1.0)
        sketcher.typeAll(mapOf(0 to 24.0, 1 to 15.0))
        sketcher.apply()
        assertEquals(1, shapes.count { it.isConstruction })
        assertEquals(15.0, paper.board.all<Constraint>().single { it.kind == Constraint.Kind.ANGULAR_DIMENSION }.value)
        assertEquals(2, sketcher.open.ids?.size)
        assertEquals(SketchState.FREE, sketcher.open.scene?.curves?.first()?.state, "Nothing of it conflicts")
    }

    /** A rectangle from the origin whose right side is asked to be level too. */
    private fun conflicted(): Uuid {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(20.0, 10.0)))
        sketcher.take(null)
        val right = shapes.first { shape -> (shape.figure as Figure.Segment).let { it.start.x == 20 * MM && it.end.x == 20 * MM } }
        sketcher.open.picks.take(listOf(SketchPick.Curve(right.id)))
        sketcher.open.holding.hold(Hold.LEVEL)
        return right.id
    }

    @Test
    fun aConstraintThatCannotHoldIsPutOnAndAskedAbout() {
        val right = conflicted()
        val against = assertNotNull(sketcher.open.holding.against)
        assertTrue(against.any { it.kind == Constraint.Kind.VERTICAL && it.members.single().id == right }, "$against")
        assertTrue(against.none { it.kind == Constraint.Kind.COINCIDENT }, "Corners are no constraints that are told of")
        assertEquals(SketchState.CONFLICT, sketcher.open.scene?.curves?.first { it.id == right }?.state)
        sketcher.open.holding.settle(isKept = false)
        assertNull(sketcher.open.holding.against)
        assertTrue(sketcher.open.scene?.conflicts.orEmpty().isEmpty())
    }

    @Test
    fun aConflictCanBeKeptOrSettledForTheNewOne() {
        val right = conflicted()
        sketcher.open.holding.accept()
        assertNull(sketcher.open.holding.against)
        assertTrue(sketcher.open.scene?.conflicts.orEmpty().isNotEmpty())
        sketcher.open.picks.take(listOf(SketchPick.Curve(right)))
        sketcher.open.holding.hold(Hold.LEVEL)
        sketcher.open.holding.settle(isKept = true)
        val about = paper.board.all<Constraint>().filter { tie -> tie.members.size == 1 && tie.members.single().id == right }
        assertEquals(setOf(Constraint.Kind.HORIZONTAL), about.mapTo(HashSet()) { it.kind })
    }

    /** Picks the curves at [places], one after the other. */
    private fun pickAll(places: List<Point>) = places.forEach { press(it, adds = true) }

    private fun assertHolds() = assertEquals(emptySet(), assertNotNull(sketcher.open.scene).conflicts)

    @Test
    fun aMirrorCopiesWhatIsPickedAcrossTheLineThatIsPickedLast() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(0.0, 30.0)))
        draw(SketchKind.LINE, listOf(mm(0.0, 10.0), mm(20.0, 15.0)))
        draw(SketchKind.ARC, listOf(mm(30.0, 10.0), mm(30.0, 15.0), mm(35.0, 10.0)))
        sketcher.take(null)
        pickAll(listOf(mm(10.0, 12.5), mm(33.5355, 13.5355)))
        assertNull(sketcher.open.copying.mirror, "The last one is no line")
        press(mm(0.0, 25.0), adds = true)
        sketcher.open.copying.mirror()
        assertEquals(5, shapes.size)
        val line = shapes.map { it.figure }.filterIsInstance<Figure.Segment>().single { it.end.x < 0 }
        assertNear(mm(0.0, 10.0), line.start)
        assertNear(mm(-20.0, 15.0), line.end)
        val arc = shapes.map { it.figure }.filterIsInstance<Figure.Arc>().single { it.center.x < 0 }
        assertNear(mm(-30.0, 10.0), arc.center)
        assertNear(mm(-30.0, 15.0), arc.start)
        assertNear(mm(-35.0, 10.0), arc.end)
        assertHolds()
        // The copy follows.
        assertTrue(drag(mm(20.0, 15.0), mm(22.0, 18.0)))
        val (axis, old, new) = shapes.map { it.figure }.filterIsInstance<Figure.Segment>()
        assertNear(mm(22.0, 18.0), old.end)
        assertNear(Point(2 * axis.start.x - old.end.x, old.end.y), new.end)
    }

    @Test
    fun aFilletRoundsACornerAndWaitsForItsRadius() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(40.0, 0.0), mm(40.0, 20.0)))
        draw(SketchKind.FILLET, listOf(mm(0.0, 0.0)))
        assertNotNull(paper.refusal, "Only one line ends there")
        draw(SketchKind.FILLET, listOf(mm(40.0, 0.0)))
        fun arc() = shapes.map { it.figure }.filterIsInstance<Figure.Arc>().single()
        assertEquals(5 * MM, arc().radius)
        assertNear(mm(35.0, 5.0), arc().center)
        assertEquals(1, ties.count { it == Kind.FIXED_RADIUS })
        assertHolds()
        val steps = paper.steps.size
        sketcher.typeAll(mapOf(0 to 8.0))
        assertEquals(5 * MM, arc().radius, "It is only tried")
        sketcher.apply()
        assertEquals(steps + 1, paper.steps.size)
        assertTrue(abs(arc().radius - 8 * MM) < 2_000, shapes.joinToString { it.figure.toString() })
        assertHolds()
        assertEquals(emptyList(), sketcher.sizes)
    }

    @Test
    fun aChamferCutsACornerOffAndKeepsItAsAPoint() {
        draw(SketchKind.LINE, listOf(mm(0.0, 0.0), mm(40.0, 0.0), mm(40.0, 20.0)))
        draw(SketchKind.CHAMFER, listOf(mm(40.0, 0.0)))
        val lines = shapes.filter { !it.isConstruction }.map { it.figure as Figure.Segment }
        assertEquals(3, lines.size)
        assertTrue(lines.any { setOf(it.start, it.end) == setOf(mm(35.0, 0.0), mm(40.0, 5.0)) })
        assertEquals(2, shapes.count { it.isConstruction })
        assertHolds()
        sketcher.typeAll(mapOf(0 to 10.0))
        sketcher.apply()
        assertHolds()
        val cut = shapes.filter { !it.isConstruction }.map { it.figure as Figure.Segment }
        assertTrue(cut.any { it.start.distance(mm(30.0, 0.0)) < 5_000 && it.end.distance(mm(40.0, 10.0)) < 5_000 }, "$cut")
    }

    @Test
    fun constraintsAreNamedByWhatTheyHold() {
        draw(SketchKind.LINE, listOf(mm(5.0, 0.0), mm(25.0, 0.0)))
        val names = SketchNames(assertNotNull(sketcher.open.scene))
        assertEquals(listOf("1. Line 20 mm level"), names.told.map(names::numbered))
        val origin = paper.board.origin
        assertEquals("Point at 5, 2.5 mm", names.point(Point(origin.x + 5 * MM, origin.y - 5 * MM / 2)))
        assertEquals("Origin", names.point(origin))
    }
}
