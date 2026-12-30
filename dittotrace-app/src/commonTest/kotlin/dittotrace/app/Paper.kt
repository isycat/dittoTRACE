package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.BoardSetup
import dittotrace.board.BoardShape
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

private const val MM = 1_000_000
