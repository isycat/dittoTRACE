package dittotrace.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.Constraint
import dittotrace.board.constraints.AddConstraint
import dittotrace.board.constraints.ConstraintDiagnoser
import dittotrace.board.edited
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid

/** Puts constraints on what is picked of the sketch on [ground] that looks like [scene]. */
internal class SketchHolding(private val ground: SketchGround, private val picks: SketchPicks, private val scene: () -> SketchScene?) {
    /** The constraint that waits for what it needs to be picked, and once it is there for the next. */
    var arming: Hold? by mutableStateOf(null)
        private set

    /** Stops waiting for what a constraint needs. */
    fun disarm() {
        arming = null
    }

    /** Puts [hold] on what is picked, or else waits for what it needs, and keeps of what is picked what is a part of that. */
    fun hold(hold: Hold) {
        val picked = scene()?.let { Picked(it, picks.all) } ?: return
        val made = hold.on(picked)
        when {
            made.isNotEmpty() -> keep(made)
            arming == hold -> disarm()
            else -> {
                arming = hold
                if (!hold.accepts(picked)) picks.take(emptyList())
            }
        }
    }

    /**
     * A press at [at] while a constraint waits: picks what that takes there, or lets go of it. A press on nothing puts it on what is
     * picked so far, as on a line before there is a second one, or else stops waiting.
     */
    fun press(at: Point, reach: Double) {
        val (hold, scene) = (arming ?: return) to (scene() ?: return)
        val one = under(at, reach)
        if (one == null) {
            if (scene.at(at, reach) != null) return ground.refuse("${hold.title} takes ${hold.wants()}")
            val made = hold.on(Picked(scene, picks.all))
            if (made.isNotEmpty()) return keep(made)
            disarm()
            return picks.take(emptyList())
        }
        picks.pick(one, adds = true)
        val picked = Picked(scene, picks.all)
        if (!hold.wantsMore(picked)) hold.on(picked).takeIf { it.isNotEmpty() }?.let(::keep)
    }

    /** What of the sketch is at [at] that the constraint that waits takes. */
    fun under(at: Point, reach: Double): SketchPick? {
        val (hold, scene) = (arming ?: return null) to (scene() ?: return null)
        return listOfNotNull(scene.at(at, reach), scene.curveAt(at, reach))
            .firstOrNull { it in picks.all || (it != SketchPick.Origin && hold.accepts(Picked(scene, picks.all + it))) }
    }

    /** Puts [ties] on the board and lets go of what is picked. Where they can't hold, nothing moves and that is asked about. */
    private fun keep(ties: List<Constraint>) {
        val board = ground.board ?: return
        picks.take(emptyList())
        ground.keep("Add constraint", board.holding(ties), emptySet())
        added = ties.first().id
    }

    /** The constraint that was put on last, until it is known what to do where it can't hold. */
    private var added: Uuid? by mutableStateOf(null)

    /** What the constraint that was put on last can't hold together with, or null where it can, or where that is settled. */
    val against: List<Constraint>? by derivedStateOf {
        val scene = added?.let { scene() }?.takeIf { added in it.conflicts }
        scene?.run { ties.filter { it.id in conflicts && it.id != added && isTold(it) } }
    }

    /** Takes the constraint [id] off the sketch. */
    fun remove(id: Uuid) {
        val board = ground.board ?: return
        picks.take(picks.all - SketchPick.Tie(id))
        ground.keep("Delete", board.without(setOf(id)), emptySet())
    }

    /** Leaves the conflict as it is. */
    fun accept() {
        added = null
    }

    /** Takes out what the last constraint can't hold with, where that [isKept], or else the constraint itself. */
    fun settle(isKept: Boolean) {
        val (board, last) = (ground.board ?: return) to (added ?: return)
        val others = against.orEmpty().mapTo(HashSet()) { it.id }
        accept()
        val tie = board.all<Constraint>().find { it.id == last } ?: return
        val without = board.without(if (isKept) others + last else setOf(last))
        ground.keep("Delete", if (isKept) without.holding(listOf(tie)) else without, emptySet())
    }
}

/** This board with [ties] on it, and what they are about moved to meet them, or where it can't be, left where it is. */
internal fun Board.holding(ties: List<Constraint>): Board {
    val made = changedJoined(ties.flatMapTo(HashSet()) { tie -> tie.members.map { it.id } }) { held ->
        ties.fold<_, Outcome<Board>>(Outcome.Done(held)) { so, tie ->
            if (so is Outcome.Done) AddConstraint(tie).applyTo(so.design) else so
        }
    }
    val new = ties.mapTo(HashSet()) { it.id }
    // A line that would shrink to nothing is left as long as it was, which meets nothing.
    val met = (made as? Outcome.Done)?.design?.takeIf { board -> ConstraintDiagnoser().diagnose(board).conflicting.none { it in new } }
    return met ?: edited { ties.forEach { add(it) } }
}
