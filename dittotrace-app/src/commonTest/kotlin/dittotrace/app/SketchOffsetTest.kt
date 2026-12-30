package dittotrace.app

import dittotrace.board.BoardShape
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Drawing curves again beside themselves. */
class SketchOffsetTest {
    private val paper = Paper()
    private val sketcher = Sketcher(paper)
    private val shapes get() = paper.board.all<BoardShape>()

    private fun mm(x: Double, y: Double) = Point((x * MM).toInt(), (y * MM).toInt())

    private fun draw(kind: SketchKind, places: List<Point>) {
        sketcher.take(kind)
        places.forEach(sketcher::press)
    }

    private fun assertNear(wanted: Point, found: Point) = assertTrue(wanted.distance(found) < 2_000, "$found is not at $wanted")

    private fun assertHolds() = assertEquals(emptySet(), assertNotNull(sketcher.open.scene).conflicts)

    @Test
    fun anOffsetFollowsThePointerUntilItIsPlaced() {
        draw(SketchKind.RECTANGLE, listOf(mm(0.0, 0.0), mm(40.0, 20.0)))
        val steps = paper.steps.size
        draw(SketchKind.OFFSET, listOf(mm(20.0, 0.0)))
        fun shown() = sketcher.open.scene!!.shapes.drop(4).map { it.figure as Figure.Segment }
        fun assertShown(far: Double) {
            val ends = shown().flatMap { listOf(it.start, it.end) }
            assertNear(mm(-far, -far), Point(ends.minOf { it.x }, ends.minOf { it.y }))
            assertNear(mm(40 + far, 20 + far), Point(ends.maxOf { it.x }, ends.maxOf { it.y }))
        }
        assertShown(4.0)
        sketcher.pointer = mm(20.0, -3.0)
        assertShown(3.0)
        sketcher.pointer = mm(20.0, 6.0)
        assertShown(-6.0)
        assertTrue(sketcher.stepBack())
        assertEquals(4, shapes.size)
        assertEquals(steps, paper.steps.size)
        sketcher.press(mm(20.0, 0.0))
        sketcher.pointer = mm(20.0, -3.0)
        sketcher.typeAll(mapOf(0 to 2.5))
        sketcher.pointer = mm(20.0, -7.0)
        sketcher.apply()
        assertEquals(listOf("Offset"), paper.steps.drop(steps))
        assertTrue(paper.isPutAway)
        assertShown(2.5)
        assertHolds()
        // One size for all four, which is changed for all of them.
        val size = sketcher.open.sizes.single { it.word == "Offset" }
        assertTrue(abs(size.value - 2.5) < 1e-3)
        sketcher.open.answer(size.key!!, 5.0)
        assertShown(5.0)
        assertHolds()
        sketcher.open.picks.take(listOf(SketchPick.Tie(size.key.tie!!)))
        sketcher.open.copying.flipOffset()
        assertEquals(8, shapes.size)
        assertShown(-5.0)
        assertHolds()
    }

    @Test
    fun anOffsetGoesRoundCornersThatTurnInAndRoundedOnes() {
        val corners = listOf(0.0 to 0.0, 40.0 to 0.0, 40.0 to 10.0, 10.0 to 10.0, 10.0 to 40.0, 0.0 to 40.0, 0.0 to 0.0)
        draw(SketchKind.LINE, corners.map { (x, y) -> mm(x, y) })
        draw(SketchKind.FILLET, listOf(mm(40.0, 0.0)))
        sketcher.typeAll(mapOf(0 to 4.0))
        sketcher.apply()
        val before = shapes.size
        draw(SketchKind.OFFSET, listOf(mm(20.0, 0.0)))
        sketcher.typeAll(mapOf(0 to 2.0))
        sketcher.apply()
        val copies = shapes.drop(before).map { it.figure }
        assertEquals(before, copies.size)
        assertTrue(abs((copies.single { it is Figure.Arc } as Figure.Arc).radius - 6 * MM) < 2_000)
        assertTrue(copies.any { it is Figure.Segment && listOf(it.start, it.end).any { end -> end.distance(mm(12.0, 12.0)) < 2_000 } })
        assertHolds()
        val size = sketcher.open.sizes.single { it.word == "Offset" }
        sketcher.open.answer(size.key!!, 3.0)
        assertHolds()
        val arc = shapes.drop(before).map { it.figure }.filterIsInstance<Figure.Arc>().single()
        assertTrue(abs(arc.radius - 7 * MM) < 2_000, "${arc.radius}")
    }

    @Test
    fun anOffsetLeavesACircleRoom() {
        draw(SketchKind.CIRCLE, listOf(mm(0.0, 0.0), mm(10.0, 0.0)))
        draw(SketchKind.OFFSET, listOf(mm(0.0, 10.0)))
        sketcher.pointer = mm(0.0, 7.0)
        assertNull(paper.refusal)
        sketcher.typeAll(mapOf(0 to 12.0))
        assertNotNull(paper.refusal)
        sketcher.apply()
        assertEquals(listOf(10, 7), shapes.map { (it.figure as Figure.Circle).radius / MM })
        assertHolds()
    }
}

private const val MM = 1_000_000
