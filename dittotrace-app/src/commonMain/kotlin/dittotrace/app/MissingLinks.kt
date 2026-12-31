package dittotrace.app

import dittotrace.board.connectivity.Connectivity
import dittotrace.board.connectivity.gapsWhileMoving
import dittotrace.geometry.Point

/** A connection of the [net] that no copper makes yet, between the items with the handles [a] and [b]. */
internal class MissingLink(val net: Int, val from: Point, val to: Point, private val a: Int, private val b: Int) {
    fun isOn(items: Set<Int>): Boolean = a in items || b in items
}

/** All connections that are missing on a board, as the shortest lines. */
internal fun Connectivity.missingLinks(): List<MissingLink> = board.nets.table.handles.asList().flatMap { net ->
    wiring(net).gaps.map { MissingLink(net, it.from.at, it.to.at, it.from.node.key.handle, it.to.node.key.handle) }
}

/** The ends of the lines for these links, two for each, while the [items] on the board of [wiring] are carried by [way]. */
internal fun List<MissingLink>.endsWhile(items: Set<Int>, way: Point?, wiring: () -> Connectivity): List<Point> {
    if (way == null) return flatMap { listOf(it.from, it.to) }
    val others = filter { !it.isOn(items) }.flatMap { listOf(it.from, it.to) }
    return others + wiring().gapsWhileMoving(items, way).filter { gap -> any { it.net == gap.net } }.flatMap { listOf(it.from, it.to) }
}

/** Those of the lines that are to be seen while the [items] are chosen. */
internal fun List<MissingLink>.shown(which: LinksShown, items: Set<Int>): List<MissingLink> = when (which) {
    LinksShown.ALL -> this
    LinksShown.CHOSEN -> filter { it.isOn(items) }
    LinksShown.NONE -> emptyList()
}
