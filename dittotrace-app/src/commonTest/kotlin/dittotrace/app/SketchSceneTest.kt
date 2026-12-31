package dittotrace.app

import androidx.compose.ui.geometry.Offset
import dittotrace.app.sketch.SketchConstraintKind
import dittotrace.app.sketch.SketchSize
import dittotrace.app.sketch.SketchState
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.drawing.Graphic
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val MM = 1_000_000

class SketchSceneTest {
    private val view = OnView(FlatEye(0.0, 0.0, 1.0), Offset.Zero)

    private fun shape(figure: Figure) = BoardShape(Uuid.random(), Graphic(figure), Layer.EDGE_CUTS)

    private fun mm(x: Int, y: Int) = Point(x * MM, y * MM)

    /** A rectangle of 30 by 20 mm whose lines are held together, two of them level and two upright, with [more] constraints. */
    private fun rectangle(more: (List<BoardShape>) -> List<Constraint> = { emptyList() }): SketchScene {
        val lines = SketchKind.RECTANGLE.figures(listOf(mm(0, 0), mm(30, 20))).map(::shape)
        val places = listOf(mm(0, 0), mm(30, 20)).map { Caught(it) }
        val board = Board().withSketched(SketchKind.RECTANGLE, lines, places, emptyMap()).edited { more(lines).forEach { add(it) } }
        return SketchScene(board, lines.mapTo(LinkedHashSet()) { it.id })
    }

    private fun fixed(shape: BoardShape) =
        Constraint(Uuid.random(), Constraint.Kind.FIXED_POSITION, listOf(Constraint.Member(shape.id, Constraint.Anchor.START)))

    private fun length(shape: BoardShape, mm: Int) =
        Constraint(Uuid.random(), Constraint.Kind.FIXED_LENGTH, listOf(Constraint.Member(shape.id)), mm.toDouble() * MM)

    @Test
    fun aRectangleHasFourPointsAndASignOnEachSide() {
        val scene = rectangle()
        assertEquals(4, scene.points.size, "Ends that are held together are one point")
        assertEquals(2, scene.marks.count { it.kind == SketchConstraintKind.LEVEL })
        assertEquals(2, scene.marks.count { it.kind == SketchConstraintKind.UPRIGHT })
        assertEquals(4, scene.marks.size)
        assertTrue(scene.curves.all { it.state == SketchState.FREE })
    }

    @Test
    fun whatCannotMoveIsDefined() {
        val scene = rectangle { (top, right) -> listOf(fixed(top), length(top, 30), length(right, 20)) }
        assertTrue(scene.curves.all { it.state == SketchState.DEFINED })
        assertTrue(scene.points.all { it.ways.isEmpty() })
    }

    @Test
    fun eachSizeOfARectangleShowsOnce() {
        assertEquals(listOf(30.0, 20.0), rectangle().sizes().map { it.value })
        val held = rectangle { (top) -> listOf(length(top, 30)) }.sizes()
        assertEquals(listOf(30.0, 20.0), held.map { it.value })
        assertEquals(listOf(true, false), held.map { it.key?.tie != null })
    }

    @Test
    fun aSizeStandsOutside() {
        val span = assertIs<SketchSize.Span>(rectangle().sizes().first().on(view))
        assertEquals("30", span.text)
        assertEquals(Offset(0f, -1f), span.side)
    }

    @Test
    fun aCircleSaysItsRadius() {
        val circle = shape(Figure.Circle(mm(0, 0), mm(3, 0)))
        val scene = SketchScene(Board().edited { add(circle) }, setOf(circle.id))
        assertEquals("R 3", assertIs<SketchSize.Radius>(scene.sizes().single().on(view)).text)
        assertEquals(1, scene.points.size)
    }

    @Test
    fun lengthsHaveFourPlacesAtMost() {
        assertEquals(listOf("39.4496", "30", "0.5", "-90"), listOf(39.44961, 30.0, 0.5, -90.0).map(::lengthWords))
    }
}
