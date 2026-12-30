package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.Constraint
import dittotrace.board.constraints.AddConstraint
import dittotrace.geometry.Point
import dittotrace.model.Outcome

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

    /** Puts [ties] on the board, one after the other, and lets go of what is picked. */
    private fun keep(ties: List<Constraint>) {
        val board = ground.board ?: return
        val made = board.changedJoined(ties.flatMapTo(HashSet()) { tie -> tie.members.map { it.id } }) { held ->
            ties.fold<_, Outcome<Board>>(Outcome.Done(held)) { so, tie ->
                if (so is Outcome.Done) AddConstraint(tie).applyTo(so.design) else so
            }
        }
        picks.take(emptyList())
        if (made is Outcome.Done) ground.keep("Add constraint", made.design, emptySet()) else ground.refuse(OVER_CONSTRAINED)
    }

    private companion object {
        const val OVER_CONSTRAINED = "This constraint over-constrains the sketch"
    }
}
