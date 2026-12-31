package dittotrace.app

import dittotrace.board.connectivity.Connectivity
import dittotrace.board.connectivity.gapsWhileMoving
import dittotrace.geometry.Point
import kotlin.math.sign

/** A connection of the [net] that no copper makes yet, between the items with the handles [a] and [b]. */
internal class MissingLink(val net: Int, val from: Point, val to: Point, private val a: Int, private val b: Int) {
    fun isOn(items: Set<Int>): Boolean = a in items || b in items

    /** The same connection with its ends at other places. */
    fun between(from: Point, to: Point): MissingLink = MissingLink(net, from, to, a, b)

    /** Whether the line crosses that of an [other] net. Two that only meet at an end don't. */
    fun crosses(other: MissingLink): Boolean = net != other.net &&
        sideOf(other.from) * sideOf(other.to) < 0 && other.sideOf(from) * other.sideOf(to) < 0

    private fun sideOf(at: Point): Int {
        val across = (to.x.toLong() - from.x) * (at.y.toLong() - from.y) - (to.y.toLong() - from.y) * (at.x.toLong() - from.x)
        return across.sign
    }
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
