package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.BoardSetup
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.drawing.Graphic
import dittotrace.drawing.Stroke
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid

/** An empty board to sketch on, with its origin far off. */
internal class Paper : SketchGround {
    override var board by mutableStateOf(Board(setup = BoardSetup(origin = Point(-500 * MM, 0))))
    val steps = ArrayList<String>()
    var area: List<Point>? = null
    var refusal: String? = null
    var isPutAway = false

    /** So that a place is caught from 0.8 mm off. */
    override val pixel = 100_000.0

    override val defaults = null

    override fun isSeen(item: BoardItem) = true

    override fun free(at: Point) = at

    override fun shapeOf(figure: Figure) = BoardShape(Uuid.random(), Graphic(figure, Stroke(50_000)), Layer.EDGE_CUTS)

    override fun keep(name: String, board: Board, chosen: Set<Uuid>) {
        this.board = board
        this.chosen = chosen
        steps += name
    }

    override fun take(corners: List<Point>) {
        area = corners
    }

    override var chosen: Set<Uuid> by mutableStateOf(emptySet())

    override fun refuse(why: String) {
        refusal = why
    }

    override fun putAway() {
        isPutAway = true
    }
}

/** The rectangle from the origin to [to] as four [lines] that hold together, two level and two upright, as boards have it since it was drawn so. */
internal fun rectangleOf(to: Point, lines: (List<Figure>) -> List<BoardShape>): Pair<Board, List<BoardShape>> {
    val corners = listOf(Point.ZERO, Point(to.x, 0), to, Point(0, to.y))
    val sides = lines(corners.indices.map { Figure.Segment(corners[it], corners[(it + 1) % corners.size]) })
    fun end(side: Int, anchor: Constraint.Anchor) = Constraint.Member(sides[side % sides.size].id, anchor)
    val board = Board().edited {
        sides.forEach { add(it) }
        for (side in sides.indices) {
            val joint = listOf(end(side, Constraint.Anchor.END), end(side + 1, Constraint.Anchor.START))
            val kind = if (side % 2 == 0) Constraint.Kind.HORIZONTAL else Constraint.Kind.VERTICAL
            add(Constraint(Uuid.random(), Constraint.Kind.COINCIDENT, joint))
            add(Constraint(Uuid.random(), kind, listOf(Constraint.Member(sides[side].id))))
        }
    }
    return board to sides
}

private const val MM = 1_000_000
