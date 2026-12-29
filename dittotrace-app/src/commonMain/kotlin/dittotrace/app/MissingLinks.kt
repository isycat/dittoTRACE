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

/** The ends of the lines for these links, two for each and by net, while the [items] on the board of [wiring] are carried by [way]. */
internal fun List<MissingLink>.endsWhile(items: Set<Int>, way: Point?, wiring: () -> Connectivity): Map<Int, List<Point>> {
    if (way == null) return groupBy({ it.net }) { listOf(it.from, it.to) }.mapValues { it.value.flatten() }
    val nets = mapTo(HashSet()) { it.net }
    val others = filter { !it.isOn(items) }.map { it.net to listOf(it.from, it.to) }
    val moved = wiring().gapsWhileMoving(items, way).filter { it.net in nets }.map { it.net to listOf(it.from, it.to) }
    return (others + moved).groupBy({ it.first }) { it.second }.mapValues { it.value.flatten() }
}

/** Those of the lines that are to be seen while the [items] are chosen. */
internal fun List<MissingLink>.shown(which: LinksShown, items: Set<Int>): List<MissingLink> = when (which) {
    LinksShown.ALL -> this
    LinksShown.CHOSEN -> filter { it.isOn(items) }
    LinksShown.NONE -> emptyList()
}
