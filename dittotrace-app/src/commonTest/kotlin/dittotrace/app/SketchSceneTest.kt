package dittotrace.app

import androidx.compose.ui.geometry.Offset
import com.isycat.compose.ditto.SketchConstraintKind
import com.isycat.compose.ditto.SketchSize
import com.isycat.compose.ditto.SketchState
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val MM = 1_000_000

class SketchSceneTest {
    private val view = OnView(FlatEye(0.0, 0.0, 1.0), Offset.Zero)

    private fun shape(figure: Figure) = BoardShape(Uuid.random(), Graphic(figure), Layer.EDGE_CUTS)

    private fun mm(x: Int, y: Int) = Point(x * MM, y * MM)

    /** A rectangle of 30 by 20 mm whose lines are held together, two of them level and two upright, with [more] constraints. */
    private fun rectangle(more: (List<BoardShape>) -> List<Constraint> = { emptyList() }): SketchScene {
        val (box, lines) = rectangleOf(mm(30, 20)) { it.map(::shape) }
        val board = box.edited { more(lines).forEach { add(it) } }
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

    @Test
    fun aRectangleSaysItsWidthAndItsHeightOutsideOfItself() {
        val box = shape(Figure.Rectangle(mm(0, 0), mm(30, 20)))
        fun sizes(board: Board) = SketchScene(board, setOf(box.id)).sizes()
        val board = Board().edited { add(box) }
        assertEquals(listOf("Width" to 30.0, "Height" to 20.0), sizes(board).map { it.word to it.value })
        val wider = assertNotNull(board.answered(assertNotNull(sizes(board)[0].key), 40.0))
        assertEquals(setOf("Width" to 40.0, "Height" to 20.0), sizes(wider).map { it.word to it.value }.toSet(), "Each only once")
        assertEquals(setOf(ShapeTie.WIDTH), wider.tiesOf(wider.all<BoardShape>().single()))
    }

    @Test
    fun allOffsetsOfOneOutlineKeepOneSize() {
        val (outer, sides) = rectangleOf(mm(30, 20)) { it.map(::shape) }
        val inner = listOf(mm(5, 5), mm(25, 5), mm(25, 15), mm(5, 15)).let { at ->
            at.indices.map {
                shape(
                    Figure.Segment(
                        at[it],
                        at[
                            (it + 1) %
                                4,
                        ],
                    ),
                )
            }
        }
        val board = outer.edited {
            inner.forEach { add(it) }
            for (side in inner.indices) {
                val next = inner[(side + 1) % 4]
                val joint =
                    listOf(Constraint.Member(inner[side].id, Constraint.Anchor.END), Constraint.Member(next.id, Constraint.Anchor.START))
                add(Constraint(Uuid.random(), Constraint.Kind.COINCIDENT, joint))
                val pair = listOf(inner[side], sides[side]).map { Constraint.Member(it.id) }
                add(Constraint(Uuid.random(), Constraint.Kind.OFFSET, pair, 5.0 * MM))
            }
            add(fixed(sides[0]))
            add(length(sides[0], 30))
            add(length(sides[1], 20))
        }
        val scene = SketchScene(board, (sides + inner).mapTo(LinkedHashSet()) { it.id })
        val offset = scene.sizes().single { it.word == "Offset" }
        val made = assertNotNull(board.answered(assertNotNull(offset.key), 3.0))
        val after = SketchScene(made, scene.ids)
        assertEquals(emptySet(), after.conflicts)
        assertEquals(3.0, after.sizes().single { it.word == "Offset" }.value, 0.001)
        assertEquals(mm(3, 3), (after.shape(inner[0].id)?.figure as Figure.Segment).start)
    }
}
