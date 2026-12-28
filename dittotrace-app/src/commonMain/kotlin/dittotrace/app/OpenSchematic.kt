package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.model.UuidPath
import dittotrace.model.compareNatural
import dittotrace.nets.NetClassFinder
import dittotrace.painting.SheetPainting
import dittotrace.project.Project
import dittotrace.schematic.FieldKind
import dittotrace.schematic.PlacedSymbol
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.connectivity.Connectivity
import dittotrace.schematic.connectivity.Nets
import dittotrace.schematic.view.SheetView

/** The schematic of a design with its nets, read from its project. */
internal class OpenSchematic private constructor(val schematic: Schematic, private val nets: Nets) {
    private val facts = nets.facts(NetClassFinder(nets.withLabelClasses(schematic.settings.netClasses)))

    /** Every net by its name, in the order that a person would sort them. */
    val netNames: List<String> = nets.names.filter { it.isNotEmpty() && nets[it]?.isBus == false }.sortedWith(::compareNatural)

    /** The parts on each sheet, by its path, in the order that a person would sort them. Symbols for power are none. */
    val parts: Map<UuidPath, List<SheetPart>> = partsOf(schematic)

    /** What [key] names, or null where that is gone. */
    fun part(key: PartKey): ChosenPart? = schematic.part(key, nets)

    /** The sheet at [path], or null where the schematic has none there. */
    fun sheet(path: UuidPath): OpenSheet? =
        SheetView(path, ComputerClock, nets = facts).takeIf { it.update(schematic) }?.let { OpenSheet(it, SheetPainting(it)) }

    companion object {
        /** Null for a design without a schematic. */
        fun of(project: Project): OpenSchematic? =
            project.loadSchematic()?.let { OpenSchematic(it, Connectivity(ComputerClock).update(it)) }
    }
}

/** One sheet, ready to be looked at. */
internal class OpenSheet(val view: SheetView, val painting: SheetPainting)

/** Names a part of a design: a symbol by its handle on the [sheet] at that path. */
internal data class PartKey(val sheet: UuidPath, val item: Int)

/** A symbol as the list of sheets names it. */
internal class SheetPart(val key: PartKey, val reference: String, val value: String)

private fun partsOf(schematic: Schematic): Map<UuidPath, List<SheetPart>> {
    val symbols = PlacedSymbols(schematic)
    return schematic.hierarchy.places.associate { place ->
        val parts = ArrayList<SheetPart>()
        schematic.fileAt(place)?.items?.forEach { handle, item ->
            if (item !is Symbol) return@forEach
            val reference = symbols.reference(PlacedSymbol(place, item))
            val value = item.fields.find { it.kind == FieldKind.VALUE }?.text.orEmpty()
            if (!reference.startsWith('#')) parts += SheetPart(PartKey(place.path, handle), reference, value)
        }
        place.path to parts.sortedWith { a, b -> compareNatural(a.reference, b.reference) }
    }
}

/** Which sheet is looked at, and where each was last looked at from. */
internal class SheetSights {
    /** The part that was chosen last and still is, on whichever sheet: the board lights it too. */
    var lit: ChosenPart? by mutableStateOf(null)

    /** The sheet in the view, or null for the first one. */
    var path: UuidPath? by mutableStateOf(null)
    private val sights = HashMap<UuidPath, SheetSight>()

    operator fun get(path: UuidPath): SheetSight = sights.getOrPut(path) { SheetSight() }
}

/** How one sheet is looked at. */
internal class SheetSight : FlatSight() {
    /** The items that are chosen, by their handles. */
    var chosen: Set<Int> by mutableStateOf(emptySet())
        private set

    /** The part that is chosen, or null where that is none or something else. */
    var part: PartKey? by mutableStateOf(null)
        private set

    /** What [part] is called. */
    var chosenPart: String? by mutableStateOf(null)
        private set

    /** Chooses the [item] of a sheet with those [parts], or nothing. */
    fun choose(item: Int?, parts: List<SheetPart>) {
        val found = parts.find { it.key.item == item }
        chosen = setOfNotNull(item)
        part = found?.key
        chosenPart = found?.reference
    }
}
