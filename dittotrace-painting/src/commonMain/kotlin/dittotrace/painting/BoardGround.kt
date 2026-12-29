package dittotrace.painting

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.edited
import dittotrace.board.view.BoardOutline
import dittotrace.board.view.closedLines
import dittotrace.geometry.PolygonSet
import dittotrace.model.Layer

/** What is board within the closed outlines, without its cut-outs. Lines that aren't closed yet count for nothing. */
fun Board.ground(): PolygonSet {
    val edges = buildList { items.forEach { handle, item -> if (item is BoardShape && item.layer == Layer.EDGE_CUTS) add(handle to item) } }
    if (edges.isEmpty()) return PolygonSet()
    val closed = closedLines(edges.map { it.second.graphic }, ACCURACY, BoardOutline.REACH).flatMapTo(HashSet()) { it.parts }
    val open = edges.filterIndexed { i, _ -> i !in closed }
    return BoardOutline.of(if (open.isEmpty()) this else edited { open.forEach { remove(it.first) } }, ACCURACY).area
}

/** The colour that a closed profile has in dittoCAD, before one sees through it. */
const val PROFILE: Rgb = 0xFFB86B

/** The same as it is seen over the empty view. */
internal val GROUND: Rgb = towardsHole(PROFILE, SEEN)

private const val ACCURACY = 5_000

/** How many hundredths of its colour a profile has, as in dittoCAD. */
private const val SEEN = 18
