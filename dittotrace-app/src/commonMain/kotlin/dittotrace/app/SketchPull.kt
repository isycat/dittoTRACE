package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.constraints.ShapesMove
import dittotrace.board.constraints.anchorPoints
import dittotrace.board.constraints.repeats
import dittotrace.board.edited
import dittotrace.board.handles.HandleDrag
import dittotrace.board.handles.handles
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.handles.Handle
import dittotrace.handles.HandleId
import dittotrace.model.Uuid

/** Something drawn that is pulled into another shape or place, with all that is tied to it. */
internal abstract class SketchPull(val before: Board) {
    /** The board as it is now. */
    var now: Board = before
        protected set

    /** The step that it is. */
    abstract val name: String

    /** What doesn't stay where it is, so that nothing can be caught on it. */
    abstract val moving: Set<Uuid>

    /** The places that what is pulled can be level with. */
    open val fixed: List<Point> get() = emptyList()

    /** Where it was held first. */
    abstract val from: Point

    abstract fun pull(to: Caught)

    /** The shapes that are other than before, by their handles. */
    val changed: Map<Int, BoardShape> get() = buildMap {
        if (now !== before) {
            now.items.forEach { handle, item -> if (item is BoardShape && before.items.find(handle) !== item) put(handle, item) }
        }
    }
}

/** Pulls the handle [held] of the [shape]: an end, a corner, a side or the edge of a circle. */
internal class HandlePull(before: Board, private val shape: BoardShape, private val held: HandleId, override val from: Point) :
    SketchPull(before) {
    val id: Uuid get() = shape.id
    override val name = "Change shape"
    override val moving = before.tiedTo(setOf(shape.id))
    override val fixed = (shape.figure as? Figure.Segment)?.run { listOf(start, end) - from }.orEmpty()
    private val drag = HandleDrag(before, before.handles.getValue(shape.id), held, leads = true)

    override fun pull(to: Caught) {
        val pulled = drag.dragTo(to.at).let { if (ShapeTie.MIDDLE in before.tiesOf(shape)) it.aboutMiddle() else it }
        now = pulled.joined(to)
    }

    /** The rectangle keeps its middle: what one side goes, the other goes too. */
    private fun Board.aboutMiddle(): Board {
        val old = (shape.figure as? Figure.Rectangle)?.box ?: return this
        val handle = handles.getValue(shape.id)
        val new = items[handle] as BoardShape
        val box = (new.figure as? Figure.Rectangle)?.box ?: return this
        val wide = (old.left - box.left) + (box.right - old.right)
        val high = (old.top - box.top) + (box.bottom - old.bottom)
        val figure = Figure.Rectangle(
            Point((old.left - wide).toInt(), (old.top - high).toInt()),
            Point((old.right + wide).toInt(), (old.bottom + high).toInt()),
            (shape.figure as Figure.Rectangle).cornerRadius,
        )
        if (figure.start.x >= figure.end.x || figure.start.y >= figure.end.y) return this
        return edited { set(handle, new.copy(graphic = new.graphic.copy(figure = figure))) }
    }

    /** What is let go on something stays there. */
    private fun Board.joined(to: Caught): Board {
        val shape = items[handles.getValue(shape.id)] as BoardShape
        val own = shape.anchorPoints().find { it.at == to.at }?.of(shape)?.takeIf { !held.isSide } ?: return this
        val (kind, on) = to.tieFor(own) ?: return this
        val tie = Constraint(Uuid.random(), kind, listOf(own, on))
        return if (all<Constraint>().any(tie::repeats)) this else edited { add(tie) }
    }

    companion object {
        /** The handles of [shape] that it is pulled by: all but the middle, by which it goes as a whole. */
        fun handlesOf(shape: BoardShape): List<Handle> {
            val all = shape.handles()?.all.orEmpty()
            return when (shape.figure) {
                is Figure.Rectangle -> all.filter { it.id.isSide || it.id.index < CORNERS }
                is Figure.Circle -> all.drop(1)
                else -> all
            }
        }

        private const val CORNERS = 4
    }
}

/** Moves the shapes of [move] as a whole, held at [from], and what is tied to them follows. */
internal class ShapesPull private constructor(before: Board, ids: Set<Uuid>, override val from: Point, private val move: ShapesMove) :
    SketchPull(before) {
    override val name = "Move"
    override val moving = before.tiedTo(ids)

    override fun pull(to: Caught) {
        now = move.moveBy(to.at - from)?.board ?: return
    }

    companion object {
        /** Null where nothing is tied to them, or not all are shapes. */
        fun of(board: Board, ids: Set<Uuid>, from: Point): ShapesPull? =
            ShapesMove.of(board, ids)?.let { ShapesPull(board, ids, from, it) }
    }
}

