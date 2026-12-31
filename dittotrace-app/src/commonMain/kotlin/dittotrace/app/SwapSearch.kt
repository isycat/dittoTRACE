package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.Pad
import dittotrace.board.PartUnit
import dittotrace.board.editing.NetSwap
import dittotrace.board.editing.withPadNetsSwapped
import dittotrace.board.view.FootprintItem
import dittotrace.geometry.Point
import dittotrace.model.UuidPath
import dittotrace.model.compareNatural
import dittotrace.netlist.NetlistSource
import dittotrace.netlist.NetlistUse
import dittotrace.netlist.netlist
import dittotrace.schematic.Schematic
import dittotrace.schematic.connectivity.Connectivity

/**
 * A gate or a pin that can be swapped: its [name], its [pads] by their numbers in the footprint, in the order that they correspond, and
 * the number of its [unit] where it is a gate.
 */
internal class SwapSide(val name: String, val pads: List<Int>, val unit: Int? = null)

/** A swap of the nets of a [pair] on the part with the handle [part]. The board [after] it has so many [fewer] crossings, or more. */
internal class Swap(val part: Int, val pair: Pair<SwapSide, SwapSide>, val fewer: Int, val after: OpenBoard) {
    val words: String get() = "${pair.first.name} and ${pair.second.name}"
}

/** Finds out what swaps on the part with the handle [part] do to the lines that are still to be routed on the board [open]. */
internal class SwapSearch(private val open: OpenBoard, private val part: Int, private val units: PartUnits) {
    private val footprint = open.view.board.items[part] as Footprint
    private val crossings = crossingsOf(open.missing)

    /** Every two gates that are alike. */
    fun gates(): List<Pair<SwapSide, SwapSide>> = pairsOf(units.gatesOf(footprint)) { a, b -> footprint.isAlike(a, b) }

    /** Those of the pins that are alike which are the best to swap, going by where the lines to them are now. */
    fun pins(): List<Pair<SwapSide, SwapSide>> {
        val all = pairsOf(pinsOf(footprint)) { a, b ->
            val (one, other) = footprint.pads[a.pads.single()] to footprint.pads[b.pads.single()]
            one.pinType == other.pinType && one.net != other.net
        }
        if (all.size <= MOST_PINS) return all
        val links = open.missing
        return all.sortedByDescending { (a, b) -> guessed(links, a.pads.single(), b.pads.single()) }.take(MOST_PINS)
    }

    /** How many crossings fewer there are if the lines to the pads [a] and [b] only change places, which is quick to find out. */
    private fun guessed(links: List<MissingLink>, a: Int, b: Int): Int {
        val (atA, atB) = placeOf(a) to placeOf(b)
        fun Point.swapped() = when (this) {
            atA -> atB
            atB -> atA
            else -> this
        }
        val (moved, still) = links.partition { it.from == atA || it.from == atB || it.to == atA || it.to == atB }
        val new = moved.map { it.between(it.from.swapped(), it.to.swapped()) }
        return moved.sumOf { link -> still.count(link::crosses) } - new.sumOf { link -> still.count(link::crosses) }
    }

    private fun placeOf(pad: Int): Point = open.view[ItemKey(part, ItemKey.Part.PAD, pad)]?.box?.center ?: Point.ZERO

    /** The board after a swap of [pair], or null where copper joins the two or is locked. */
    fun tried(pair: Pair<SwapSide, SwapSide>): Swap? {
        var rules = open.rules
        for ((one, other) in pair.first.pads zip pair.second.pads) {
            if (one == other) continue
            val swapped = rules.facts.connectivity.value.withPadNetsSwapped(listOf(one, other).map { ItemKey(part, ItemKey.Part.PAD, it) })
            rules = rules.after((swapped as? NetSwap.Done)?.board ?: return null)
        }
        if (rules === open.rules) return null
        val after = open.with(rules)
        return Swap(part, pair, crossings - crossingsOf(after.missing), after)
    }

    companion object {
        /** So many swaps of pins are tried and offered. */
        private const val MOST_PINS = 24

        /** The parts of [open] with two gates or pins that can be swapped. */
        fun partsOf(open: OpenBoard, units: PartUnits): List<Pair<Int, Footprint>> = buildList {
            open.view.forEach { item ->
                val footprint = (item as? FootprintItem)?.item ?: return@forEach
                if (units.gatesOf(footprint).isNotEmpty() || pinsOf(footprint).size > 2) add(item.key.handle to footprint)
            }
        }.sortedWith { a, b -> compareNatural(a.second.reference, b.second.reference) }

        /** The pins of [footprint] that take or give a signal. */
        private fun pinsOf(footprint: Footprint): List<SwapSide> {
            val pads = footprint.pads.withIndex().filter { (_, pad) -> pad.number.isNotEmpty() && pad.isForSignals }
            return pads.groupBy {
                it.value.number
            }.values.mapNotNull { it.singleOrNull() }.map { (i, pad) -> SwapSide(pad.number, listOf(i)) }
        }

        private val Pad.isForSignals: Boolean
            get() = net != NO_NET && !pinType.startsWith("power") && !pinType.contains("no_connect")
        private const val NO_NET = 0

        private fun pairsOf(sides: List<SwapSide>, fits: (SwapSide, SwapSide) -> Boolean): List<Pair<SwapSide, SwapSide>> =
            sides.flatMapIndexed { i, one -> sides.drop(i + 1).filter { fits(one, it) }.map { one to it } }

        /** How often [links] of different nets cross. */
        fun crossingsOf(links: List<MissingLink>): Int =
            links.withIndex().sumOf { (i, link) -> (i + 1..links.lastIndex).count { link.crosses(links[it]) } }
    }
}

/** Whether the pins of two gates are of the same types, one by one. */
private fun Footprint.isAlike(a: SwapSide, b: SwapSide): Boolean =
    a.pads.size == b.pads.size && a.pads.zip(b.pads).all { (one, other) -> pads[one].pinType == pads[other].pinType }

/** The units of the parts of a board: as the footprints say it or, where they are older than that, as the [schematic] has it. */
internal class PartUnits private constructor(private val inSchematic: Map<UuidPath, List<PartUnit>>) {
    /** The gates of [footprint] of which there is another like it. */
    fun gatesOf(footprint: Footprint): List<SwapSide> {
        val units = footprint.origin.units.ifEmpty { inSchematic[footprint.origin.path].orEmpty() }
        val sides = units.mapIndexedNotNull { i, unit ->
            val pads = unit.pins.map { pin -> footprint.pads.indexOfFirst { it.number == pin } }
            SwapSide(unit.name, pads, unit = i + 1).takeIf { pads.isNotEmpty() && -1 !in pads }
        }
        return sides.filter { side -> sides.any { it !== side && footprint.isAlike(side, it) } }
    }

    companion object {
        val NONE = PartUnits(emptyMap())

        fun of(schematic: Schematic): PartUnits {
            val parts = NetlistSource(
                schematic,
                Connectivity(ComputerClock).update(schematic),
                ComputerClock,
            ).netlist(NetlistUse.BOARD).parts
            return PartUnits(
                parts.flatMap { part ->
                    val units = part.units.map { PartUnit(it.name, it.pins) }
                    (part.otherIds + part.id).map { part.sheet + it to units }
                }.toMap(),
            )
        }
    }
}
