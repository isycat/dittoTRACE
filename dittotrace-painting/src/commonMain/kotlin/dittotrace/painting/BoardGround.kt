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

private const val ACCURACY = 5_000

/** How many hundredths of the colour of its edge the board itself has, so that holes and slots are seen to go through it. */
internal const val FACE_PERCENT = 11

/** The same as a share, for what is drawn over the board instead. */
const val FACE_ALPHA = FACE_PERCENT / 100f
