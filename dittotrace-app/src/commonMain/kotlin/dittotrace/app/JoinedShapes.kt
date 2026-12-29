package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.constraints.anchorPoints
import dittotrace.board.constraints.repeats
import dittotrace.board.edited
import dittotrace.board.view.BoardOutline
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid

/** This with all of [shapes] on its layer whose ends join it, one after the other: the whole outline that a line is part of. */
internal fun BoardShape.joined(shapes: List<BoardShape>): Set<Uuid> {
    val byEnd = HashMap<Pair<Int, Int>, MutableList<Pair<Point, BoardShape>>>()
    for (shape in shapes) if (shape.layer == layer) shape.ends().forEach { byEnd.getOrPut(it.cell()) { ArrayList() } += it to shape }
    val found = hashSetOf(id)
    val next = ArrayDeque(listOf(this))
    while (next.isNotEmpty()) {
        for (end in next.removeFirst().ends()) {
            val (column, row) = end.cell()
            val near = (column - 1..column + 1).flatMap { x -> (row - 1..row + 1).flatMap { y -> byEnd[x to y].orEmpty() } }
            for ((at, shape) in near) if (at.distance(end) <= BoardOutline.REACH && found.add(shape.id)) next += shape
        }
    }
    return found
}

/**
 * This with ties that hold the ends together which only lie on each other, in all that is joined to the shapes [ids], and those new ties.
 * Lines from elsewhere so stay an outline while one of them is pulled.
 */
internal fun Board.withEndsHeld(ids: Set<Uuid>): Pair<Board, List<Uuid>> {
    val shapes = all<BoardShape>()
    val joined = shapes.filter { it.id in ids }.flatMapTo(HashSet()) { it.joined(shapes) }
    if (joined.size !in 2..MOST_HELD) return this to emptyList()
    val ends = shapes.filter { it.id in joined }.flatMap { shape -> shape.endPoints().map { it to shape } }
    val held = all<Constraint>()
    val ties = ends.flatMapIndexed { i, (one, shape) ->
        ends.drop(i + 1).filter { (other, on) ->
            on.id != shape.id && on.layer == shape.layer &&
                other.at.distance(one.at) <= BoardOutline.REACH
        }
            .take(1).map { (other, on) -> Constraint(Uuid.random(), Constraint.Kind.COINCIDENT, listOf(one.of(shape), other.of(on))) }
    }.filter { tie -> held.none(tie::repeats) }
    if (ties.isEmpty()) return this to emptyList()
    return edited { ties.forEach { add(it) } } to ties.map { it.id }
}

/** This after [change], with the shapes [ids] kept joined to those whose ends lie on theirs. */
internal fun Board.changedJoined(ids: Set<Uuid>, change: (Board) -> Outcome<Board>): Outcome<Board> {
    val (held, ties) = withEndsHeld(ids)
    return when (val made = change(held)) {
        is Outcome.Refused -> made
        is Outcome.Done -> if (ties.isEmpty()) made else Outcome.Done(made.design.without(ties.toSet()))
    }
}

/** From so many lines on, each is pulled alone: holding them all would take longer than a picture. */
private const val MOST_HELD = 150

/** The two ends of a line or an arc. A closed shape has none. */
private fun BoardShape.endPoints() = anchorPoints().filter { it.anchor == Constraint.Anchor.START || it.anchor == Constraint.Anchor.END }

private fun BoardShape.ends(): List<Point> = endPoints().map { it.at }

private fun Point.cell() = x.floorDiv(BoardOutline.REACH) to y.floorDiv(BoardOutline.REACH)
