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

class SketchOriginTest {
    private fun mm(x: Int, y: Int) = Point(x * MM, y * MM)

    private fun shape(figure: Figure) = BoardShape(Uuid.random(), Graphic(figure), Layer.EDGE_CUTS)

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

    private fun Board.withShapes(vararg shapes: BoardShape): Board = edited { shapes.forEach { add(it) } }
}
