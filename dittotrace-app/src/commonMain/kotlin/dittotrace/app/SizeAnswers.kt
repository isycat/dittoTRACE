package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Kind
import dittotrace.board.constraints.AddConstraint
import dittotrace.board.constraints.ConstraintDiagnoser
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye

/** This board with the size [key] held at [value], in millimetres or degrees, or null where there is no such size. */
internal fun Board.answered(key: SizeKey, value: Double): Board? {
    val old = all<Constraint>().find { it.id == key.tie }
    if (old != null) return resized(old, if (old.kind == Kind.ANGULAR_DIMENSION) value else value * FlatEye.BOARD_UNITS)
    val shape = key.measured?.let { handles[it] }?.let(items::find) as? BoardShape ?: return null
    val (kind, members) = when {
        key.side != null -> Kind.FIXED_LENGTH to shape.corners(key.side)
        shape.figure is Figure.Segment -> Kind.FIXED_LENGTH to listOf(Constraint.Member(shape.id))
        else -> Kind.FIXED_RADIUS to listOf(Constraint.Member(shape.id))
    }
    return holding(listOf(Constraint(Uuid.random(), kind, members, value * FlatEye.BOARD_UNITS)))
}

/** This board with [value] as the size that [old] holds, in nanometres or degrees. */
private fun Board.resized(old: Constraint, value: Double): Board = offsetsWith(old).let { all ->
    without(all.mapTo(HashSet()) { it.id }).holding(all.map { it.copy(value = value) })
}

/** The offsets that share one size with [tie]: those whose copies are joined with its copy, on and on. It is among them. */
internal fun Board.offsetsWith(tie: Constraint): List<Constraint> {
    if (tie.kind != Kind.OFFSET) return listOf(tie)
    val ties = all<Constraint>()
    val offsets = ties.filter { it.kind == Kind.OFFSET }.associateBy { it.members[0].id }
    val joined = HashMap<Uuid, MutableList<Uuid>>()
    for (joint in ties) {
        val (a, b) = joint.members.takeIf { joint.kind == Kind.COINCIDENT && it.size == 2 } ?: continue
        if (a.id !in offsets || b.id !in offsets) continue
        joined.getOrPut(a.id, ::ArrayList) += b.id
        joined.getOrPut(b.id, ::ArrayList) += a.id
    }
    val found = linkedSetOf(tie.members[0].id)
    val open = ArrayDeque(found)
    while (open.isNotEmpty()) joined[open.removeFirst()].orEmpty().filterTo(open, found::add)
    return ties.filter { it.kind == Kind.OFFSET && it.members[0].id in found }
}

/** This board with [ties] on it, and what they are about moved to meet them, or where it can't be, left where it is. */
internal fun Board.holding(ties: List<Constraint>): Board {
    val made = changedJoined(ties.flatMapTo(HashSet()) { tie -> tie.members.map { it.id } } - Constraint.ORIGIN) { held ->
        ties.fold<_, Outcome<Board>>(Outcome.Done(held)) { so, tie ->
            if (so is Outcome.Done) AddConstraint(tie).applyTo(so.design) else so
        }
    }
    val new = ties.mapTo(HashSet()) { it.id }
    // A line that would shrink to nothing is left as long as it was, which meets nothing.
    val met = (made as? Outcome.Done)?.design?.takeIf { board -> ConstraintDiagnoser().diagnose(board).conflicting.none { it in new } }
    return met ?: edited { ties.forEach { add(it) } }
}
