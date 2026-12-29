package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.geometry.Point
import dittotrace.model.Uuid

/** Pulls what is drawn on a [ground] into shape by its ends, corners and sides, or moves it with what is tied to it. */
internal class SketchPuller(private val ground: SketchGround) {
    /** What is pulled, while something is. */
    var pull: SketchPull? by mutableStateOf(null)
        private set

    /** The shapes that are other while something is pulled. */
    var pulled: Map<Int, BoardShape> by mutableStateOf(emptyMap())
        private set

    /** Where the point that is pulled is, if it is one. */
    var to: Caught? by mutableStateOf(null)
        private set

    private var pressed = Point.ZERO

    /** The ties that hold ends together only while something is pulled. */
    private var held: List<Uuid> = emptyList()

    /**
     * Begins to pull one of [shapes] by what of it is at [at], or else to move all things [whole] where they are tied shapes. Several
     * things only move. Whether it did.
     */
    fun lift(at: Point, shapes: List<BoardShape>, whole: Set<Uuid>): Boolean {
        val board = ground.board ?: return false
        val hold = shapes.filter { !it.isLocked && whole.size <= 1 }.firstNotNullOfOrNull { shape ->
            HandlePull.handleAt(shape, at, SKETCH_REACH * ground.pixel)?.let { shape to it }
        }
        val (joined, ties) = board.withEndsHeld(hold?.let { (shape, _) -> setOf(shape.id) } ?: whole)
        val new = if (hold != null) {
            // What is held is the edge itself, though it was pressed a little beside.
            HandlePull(joined, hold.first, hold.second.id, hold.first.figure.nearest(at) ?: at)
        } else {
            ShapesPull.of(joined, whole, at)?.takeIf { pull -> pull.moving.none { joined.isLocked(it) } }
        }
        held = ties
        pressed = at
        pull = new
        return new != null
    }

    private fun Board.isLocked(id: Uuid) = handles[id]?.let(items::find)?.isLocked == true

    /** Pulls on to [at]; a point goes to what is [caught] there. */
    fun carry(at: Point, caught: (Point) -> Caught) {
        val pull = pull ?: return
        // What is no point keeps the place on the grid that it had.
        val aim = if (pull.isPoint) caught(at) else Caught(pull.from + (ground.free(at) - ground.free(pressed)))
        to = aim.takeIf { pull.isPoint }
        pull.pull(aim)
        pulled = pull.changed
    }

    /** Lets go of what is pulled, and keeps it as it is now. Whether there was anything. */
    fun letGo(): Boolean {
        val done = pull ?: return false
        val isChanged = pulled.isNotEmpty()
        val ties = held
        drop()
        if (isChanged) ground.keep(done.name, if (ties.isEmpty()) done.now else done.now.without(ties.toSet()), emptySet())
        return true
    }

    /** Puts what is pulled back. Whether there was anything. */
    fun drop(): Boolean {
        val had = pull != null
        pull = null
        pulled = emptyMap()
        to = null
        held = emptyList()
        return had
    }
}
