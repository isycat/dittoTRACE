package dittotrace.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.SketchState
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.model.Uuid

/** The lines on a [ground] whose points, constraints and sizes show: those being drawn with a tool [inHand], or else what is chosen. */
internal class DrawnScene(private val ground: SketchGround, private val puller: SketchPuller, private val inHand: () -> SketchKind?) {
    /** What was drawn since the tool was taken. */
    private var drawn: Set<Uuid> by mutableStateOf(emptySet())

    /** What is drawn or chosen with all that is joined to it, or null where that is nothing of the kind. */
    private val ids: Set<Uuid>? by derivedStateOf {
        val board = ground.board
        val kind = inHand()
        when {
            board == null || kind == SketchKind.AREA || kind == SketchKind.DIMENSION -> null
            kind != null -> drawn.filterTo(LinkedHashSet()) { it in board.handles }.let { board.shownWith(it) }
            else -> ground.chosen.takeIf { chosen ->
                chosen.isNotEmpty() && board.joinedTo(chosen.take(1)).containsAll(chosen)
            }?.let { board.shownWith(it) }
        }
    }

    /** What it looks like, as far as something is pulled now. */
    val scene: SketchScene? by derivedStateOf {
        val board = puller.pull?.let { pull ->
            puller.pulled
            pull.now
        } ?: ground.board
        ids?.let { ids -> board?.let { SketchScene(it, ids) } }
    }

    /** Whether the axes through the origin show, which places come to while something is drawn or pulled. */
    val hasAxes: Boolean get() = scene != null && (inHand() != null || puller.pull != null)

    val sizes: List<SceneSize> by derivedStateOf { scene?.sizes().orEmpty() }

    val chosen: Set<Uuid> get() = ground.chosen

    /** The constraint whose sign the pointer is on. */
    var pointedTie: Uuid? by mutableStateOf(null)

    /** The size whose field is open. */
    var asked: SizeKey? by mutableStateOf(null)

    /** Begins anew, with nothing drawn. */
    fun clear() {
        drawn = emptySet()
        asked = null
    }

    /** Takes the new [shapes] into it. */
    fun add(shapes: List<BoardShape>) {
        drawn = drawn + shapes.map { it.id }
    }

    /** Gives the size [key] the [value] in millimetres or degrees, which it then keeps. */
    fun answer(key: SizeKey, value: Double) {
        asked = null
        val board = ground.board ?: return
        val chosen = ground.chosen
        ground.keep("Change size", board.answered(key, value) ?: return, chosen)
    }
}

/** All that is joined to any of [shapes], these among them. */
private fun Board.joinedTo(shapes: Collection<Uuid>): Set<Uuid> {
    val found = LinkedHashSet<Uuid>()
    val all by lazy { all<BoardShape>().toList() }
    for (id in shapes) {
        if (id !in found) (handles[id]?.let(items::find) as? BoardShape)?.let { found += it.joined(all) + id }
    }
    return found
}

/** What shows with [shapes]: all that is joined to them, or where that is very much, as in a drawing from a file, only they themselves. */
private fun Board.shownWith(shapes: Set<Uuid>): Set<Uuid> = joinedTo(shapes).let { if (it.size <= MOST_JOINED) it else shapes }

private const val MOST_JOINED = 200

/** Whether something can still go somewhere. */
internal val ScenePoint.state: SketchState get() = if (ways.isEmpty()) SketchState.DEFINED else SketchState.FREE

/** What the constraints [ids] are about. */
internal fun DrawnScene.heldBy(ids: Set<Uuid>): Set<Constraint.Member> = scene?.heldBy(ids).orEmpty()
