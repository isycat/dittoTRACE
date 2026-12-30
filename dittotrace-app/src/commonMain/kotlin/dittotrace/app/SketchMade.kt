package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.Constraint
import dittotrace.board.edited
import dittotrace.model.Uuid

/** The size of the corner that was just made on [ground], which waits to be typed: what is typed shows at once, and Enter keeps it. */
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

    /** Shows the sketch with [typed] as the size, or as it was where nothing is typed. */
    fun type(typed: Typed) {
        val board = ground.board ?: return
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
        drop()
        if (typed != null) ground.keep("Change size", typed, emptySet())
        return had
    }

    /** Gives up what is typed, and waits no longer. */
    private fun drop() {
        tie = null
        trial = null
    }
}

/** This board with [value] as the size that [old] holds, in nanometres or degrees, which comes of [sum]. */
internal fun Board.resized(old: Constraint, value: Double, sum: String?): Board =
    without(setOf(old.id)).holding(listOf(old.copy(value = value).withSum(sum)))
