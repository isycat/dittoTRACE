package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.Constraint
import dittotrace.board.edited
import dittotrace.geometry.Point
import dittotrace.model.Uuid

/**
 * The size of the corner that was just made on [ground], or of an offset that is being placed there, which waits to be typed: what is typed
 * shows at once, and Enter keeps it.
 */
internal class SketchMade(private val ground: SketchGround) {
    /** The constraint that has the size, or null while none waits. */
    var tie: Uuid? by mutableStateOf(null)
        private set

    /** The board with what is typed so far, or null while nothing is. */
    var trial: Board? by mutableStateOf(null)
        private set

    /** The size as it is now in the sketch that looks like [scene]. */
    fun sizes(scene: SketchScene?): List<DrawnSize> {
        val size = tie?.let { id -> scene?.sizes()?.find { it.key?.tie == id } } ?: return emptyList()
        return listOf(DrawnSize(size.word, size.value, on = size.on))
    }

    /** Makes what waits in another size, or null where it can't. */
    private var remade: (Double) -> Board? = { null }

    /** The board on which that was made. */
    private var on: Board? = null

    /** Waits for the size that [tie] has. What was made on the board now is [remade] in the size that is typed. */
    fun wait(tie: Uuid, remade: (Double) -> Board?) {
        this.tie = tie
        this.remade = remade
        on = ground.board
        trial = null
    }

    private var placing: OffsetPlacing? by mutableStateOf(null)

    /** Whether an offset goes to where the pointer is, until it is placed. */
    val isPlacing: Boolean get() = placing != null

    /** Whether a distance is typed for it, so that the pointer doesn't change that. */
    private var isTyped = false

    /** Tries [offset] on the board, which is there once it is placed. */
    fun place(offset: OffsetPlacing) {
        val made = offset.made ?: return ground.refuse(OffsetPlacing.NO_ROOM)
        placing = offset
        isTyped = false
        on = ground.board
        tie = made.size
        trial = made.board
    }

    /** Takes the offset that is being placed to the pointer at [to], which begins once that is [reach] from the press. */
    fun follow(to: Point, reach: Double) {
        val placing = placing ?: return
        // After an undo, what is offset may be gone.
        if (ground.board !== on) return drop()
        if (!isTyped && placing.follows(to, reach)) show(placing.to(to))
    }

    /** Shows the offset on [board], or says that there is none so far off. */
    private fun show(board: Board?) {
        if (board == null) return ground.refuse(OffsetPlacing.NO_ROOM)
        ground.forgive(OffsetPlacing.NO_ROOM)
        trial = board
    }

    /** Leaves an offset that is being placed where it is. Whether there was one. */
    fun putDown(): Boolean = isPlacing.also {
        if (it) {
            settle()
            ground.putAway()
        }
    }

    /** Takes back an offset that is being placed. Whether there was one. */
    fun cancel(): Boolean = isPlacing.also { if (it) drop() }

    /** Shows the sketch with [typed] as the size, or as it was where nothing is typed. */
    fun type(typed: Typed) {
        val board = ground.board ?: return
        placing?.let { offset ->
            isTyped = !typed.isEmpty
            if (isTyped) show(offset.typed(typed))
            return
        }
        val old = tie?.let { id -> board.all<Constraint>().find { it.id == id } } ?: return
        trial = typed[0]?.let { size ->
            // Made anew, all but the corner stays where it is, which it needn't where the constraints are met in another way.
            val made = remade(size).takeIf { board === on }
            made?.edited { this[made.handles.getValue(old.id)] = old.copy(value = size).withSum(typed.sum(0)) }
                ?: board.resized(old, size, typed.sum(0))
        }
    }

    /** Keeps what is typed, and waits no longer. Whether anything waited. */
    fun settle(): Boolean {
        val (had, typed) = (tie != null) to trial
        val step = if (isPlacing) "Offset" else "Change size"
        val isOn = !isPlacing || ground.board === on
        drop()
        if (typed != null && isOn) ground.keep(step, typed, emptySet())
        return had
    }

    /** Gives up what is typed, and waits no longer. */
    private fun drop() {
        tie = null
        trial = null
        placing = null
    }
}

/** This board with [value] as the size that [old] holds, in nanometres or degrees, which comes of [sum]. */
internal fun Board.resized(old: Constraint, value: Double, sum: String?): Board = offsetsWith(old).let { all ->
    // What is offset stays where it is.
    val moved = if (old.kind == Constraint.Kind.OFFSET) withOffsetsAt(all, value) else this
    moved.without(all.mapTo(HashSet()) { it.id }).holding(all.map { it.copy(value = value).withSum(sum) })
}
