package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.drawing.Graphic
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MM = 1_000_000

class SketchGripTest {
    private fun mm(x: Int, y: Int) = Point(x * MM, y * MM)

    private fun line(ax: Int, ay: Int, bx: Int, by: Int) =
        BoardShape(Uuid.random(), Graphic(Figure.Segment(mm(ax, ay), mm(bx, by))), Layer.EDGE_CUTS)

    private fun scene(vararg shapes: BoardShape, ties: List<Constraint> = emptyList()) = SketchScene(
        Board().edited {
            shapes.forEach { add(it) }
            ties.forEach { add(it) }
        },
        shapes.mapTo(LinkedHashSet()) { it.id },
    )

    private fun fixed(shape: BoardShape, anchor: Constraint.Anchor) =
        Constraint(Uuid.random(), Constraint.Kind.FIXED_POSITION, listOf(Constraint.Member(shape.id, anchor)))

    private fun SketchPull.lineOf(shape: BoardShape) = (now.items[now.handles.getValue(shape.id)] as BoardShape).figure as Figure.Segment

    private fun end(shape: BoardShape, anchor: Constraint.Anchor) = SketchPick.End(Constraint.Member(shape.id, anchor))

    @Test
    fun oneEdgeIsMovedByItsMiddleAndSeveralThingsByTheirs() {
        val (a, b) = line(0, 0, 30, 0) to line(30, 0, 30, 20)
        val scene = scene(a, b)
        val edge = assertIs<SketchGrip.Edge>(scene.gripOf(listOf(SketchPick.Curve(a.id))))
        assertEquals(mm(15, 0), edge.at)
        val whole = assertIs<SketchGrip.Whole>(scene.gripOf(listOf(SketchPick.Curve(a.id), SketchPick.Curve(b.id))))
        assertEquals(mm(15, 10), whole.at)
    }

    @Test
    fun aPointAndWhatCannotMoveHaveNone() {
        val a = line(0, 0, 30, 0)
        assertNull(scene(a).gripOf(listOf(end(a, Constraint.Anchor.START))))
        val held = scene(a, ties = listOf(fixed(a, Constraint.Anchor.START), fixed(a, Constraint.Anchor.END)))
        assertNull(held.gripOf(listOf(SketchPick.Curve(a.id))))
        assertNull(held.pullOf(listOf(SketchPick.Curve(a.id), end(a, Constraint.Anchor.START)), mm(0, 0)))
    }

    @Test
    fun allThatIsPickedGoesTogetherAndItsNeighboursFollow() {
        val (a, b, c) = Triple(line(0, 0, 30, 0), line(30, 0, 30, 20), line(50, 0, 50, 20))
        val picks = listOf(SketchPick.Curve(a.id), end(c, Constraint.Anchor.END))
        val pull = assertNotNull(scene(a, b, c).pullOf(picks, mm(0, 0)))
        pull.pull(Caught(mm(4, 5)))
        assertEquals(Figure.Segment(mm(4, 5), mm(34, 5)), pull.lineOf(a))
        assertEquals(Figure.Segment(mm(34, 5), mm(30, 20)), pull.lineOf(b))
        assertEquals(Figure.Segment(mm(50, 0), mm(54, 25)), pull.lineOf(c))
    }

    @Test
    fun anEdgeGoesAsFarAsWhatHoldsItLetsIt() {
        val a = line(0, 0, 30, 0)
        val pull =
            assertNotNull(scene(a, ties = listOf(fixed(a, Constraint.Anchor.START))).pullOf(listOf(SketchPick.Curve(a.id)), mm(15, 0)))
        pull.pull(Caught(mm(15, 6)))
        assertEquals(Figure.Segment(mm(0, 0), mm(30, 6)), pull.lineOf(a))
    }

    @Test
    fun aSideThatIsHeldLevelAndUprightWithALengthIsAConflictAndNoCrash() {
        val (box, lines) = rectangleOf(mm(30, 20)) { sides -> sides.map { BoardShape(Uuid.random(), Graphic(it), Layer.EDGE_CUTS) } }
        val board = box.edited {
            for ((side, long) in listOf(0 to 30.0, 1 to 20.0)) {
                add(Constraint(Uuid.random(), Constraint.Kind.FIXED_LENGTH, listOf(Constraint.Member(lines[side].id)), long * MM))
            }
        }
        val upright = Constraint(Uuid.random(), Constraint.Kind.VERTICAL, listOf(Constraint.Member(lines[0].id)))
        val scene = SketchScene(board.holding(listOf(upright)), lines.mapTo(LinkedHashSet()) { it.id })
        assertTrue(upright.id in scene.conflicts)
    }
}
