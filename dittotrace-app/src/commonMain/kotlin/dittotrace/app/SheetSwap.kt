package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.netlist.belowTop
import dittotrace.schematic.PlacedSymbol
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.editing.SwapPins

/** Swaps gates or pins of the part that [footprint] is for on the sheets of a [schematic], as they were swapped on the board. */
internal class SheetSwap(private val schematic: Schematic, private val footprint: Footprint) {
    private val symbols = PlacedSymbols(schematic)

    /** The symbols of all units of the part. */
    private val own: List<PlacedSymbol> by lazy {
        val all = symbols.all
        val first = all.find { it.place.path.belowTop + it.symbol.id == footprint.origin.path }
        val name = first?.let(::nameOf) ?: footprint.reference
        all.filter { nameOf(it) == name }
    }

    private fun nameOf(it: PlacedSymbol) = symbols.reference(it, withUnit = false)

    /** The schematic with the two of [pair] in each other's place, or null where it can't be done on the sheets. */
    fun swapped(pair: Pair<SwapSide, SwapSide>): Schematic? {
        val (a, b) = pair.first.unit to pair.second.unit
        return if (a != null && b != null) withUnits(mapOf(a to b, b to a)) else withPins(pair.first.name, pair.second.name)
    }

    /**
     * With the symbol of each unit that is a key of [units] as that which it leads to. A library that locks the units of a part only
     * says that not all are alike, and those that are swapped were found to be.
     */
    private fun withUnits(units: Map<Int, Int>): Schematic? {
        val moved = own.filter { it.unit in units }
        if (moved.isEmpty() || moved.any { it.symbol.isLocked }) return null
        return moved.fold(schematic) { now, placed ->
            val path = placed.place.file ?: return null
            val unit = units.getValue(placed.unit)
            now.withSymbol(path, placed.symbol.id) { symbol ->
                val instances = symbol.instances.map { if (it.path == placed.place.path) it.copy(unit = unit) else it }
                symbol.copy(unit = unit, instances = instances)
            }
        }
    }

    /** With the pins of these numbers in each other's place on the one symbol that has both. */
    private fun withPins(a: String, b: String): Schematic? {
        val placed = own.singleOrNull { placed ->
            val numbers = symbols.drawn(placed)?.pins.orEmpty().filter { it.unit == 0 || it.unit == placed.unit }.map { it.number }
            a in numbers && b in numbers
        } ?: return null
        val path = placed.place.file ?: return null
        val handle = schematic.files.getValue(path).items.handles.asList().first {
            schematic.files[path]?.items?.find(it) === placed.symbol
        }
        return (SwapPins(path, handle, listOf(a, b), Uuid.random()).applyTo(schematic) as? Outcome.Done)?.design
    }
}

private fun Schematic.withSymbol(path: String, id: Uuid, change: (Symbol) -> Symbol): Schematic {
    val file = files.getValue(path)
    val items = file.items.edited {
        file.items.forEach { handle, item -> if (item is Symbol && item.id == id) set(handle, change(item)) }
    }
    return withFile(path, file.copy(items = items))
}
