package dittotrace.app

import dittotrace.geometry.Point
import dittotrace.geometry.Segment
import dittotrace.geometry.contains
import dittotrace.schematic.BusEntry
import dittotrace.schematic.Junction
import dittotrace.schematic.Label
import dittotrace.schematic.Line
import dittotrace.schematic.NoConnect
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.SheetFile
import dittotrace.schematic.Symbol
import dittotrace.schematic.connectionPoints
import dittotrace.schematic.isWired

/** Finds what joins parts on the sheet [file]: wires, their names, and symbols for power. */
internal class SheetWiring(private val file: SheetFile) {
    private val all = file.items.handles.asList()
    private val points = all.associateWith { file.connectionPoints(file.items[it]) }
    private val wiring = all.filterTo(LinkedHashSet()) { file.items[it].isWiring }

    private val SchematicItem.isWiring: Boolean
        get() = when (this) {
            is Line -> isWired
            is Junction, is NoConnect, is BusEntry, is Label -> true
            is Symbol -> file.symbols[libraryName]?.isPower == true
            else -> false
        }

    /**
     * What is [chosen] with its wiring, where that was not chosen by hand. Of wiring that goes on to other parts, only what lies
     * between those that are chosen.
     */
    fun with(chosen: Set<Int>): Set<Int> {
        if (chosen.any { file.items.find(it) is Line }) return chosen
        val left = LinkedHashSet(wiring - chosen)
        val found = HashSet(chosen)
        while (left.isNotEmpty()) {
            val network = networkOf(left.first(), left)
            left -= network
            if (network.none { item -> chosen.any { joins(item, it) } }) continue
            val goesOn = all.any { other -> other !in chosen && other !in wiring && network.any { joins(it, other) } }
            found += if (goesOn) between(chosen, network) else network
        }
        return found
    }

    /** All of [among] that hangs together with [first]. */
    private fun networkOf(first: Int, among: Set<Int>): Set<Int> {
        val found = linkedSetOf(first)
        val next = arrayListOf(first)
        while (next.isNotEmpty()) {
            val at = next.removeLast()
            for (other in among) if (other !in found && joins(at, other)) next += other.also(found::add)
        }
        return found
    }

    /** What is left of [network] when all ends are taken off that lead to nothing that is [chosen]. */
    private fun between(chosen: Set<Int>, network: Set<Int>): Set<Int> {
        val kept = HashSet(network)
        do {
            val loose = kept.filter { item ->
                val others = chosen + kept - item
                val met = others.flatMapTo(HashSet()) { meetings(item, it) }
                met.size < if (file.items[item] is Line) 2 else 1
            }
            kept -= loose.toSet()
        } while (loose.isNotEmpty())
        return kept
    }

    private fun joins(one: Int, other: Int) = meetings(one, other).isNotEmpty()

    /** The places where [one] and [other] are joined. */
    private fun meetings(one: Int, other: Int): List<Point> =
        points.getValue(one).filter { isOn(other, it) } + points.getValue(other).filter { isOn(one, it) }

    private fun isOn(item: Int, at: Point): Boolean {
        val line = file.items[item] as? Line ?: return at in points.getValue(item)
        return line.isWired && Segment(line.start, line.end).contains(at)
    }
}
