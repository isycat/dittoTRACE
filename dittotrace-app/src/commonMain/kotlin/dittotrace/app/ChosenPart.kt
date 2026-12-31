package dittotrace.app

import dittotrace.model.LibraryId
import dittotrace.model.Outcome
import dittotrace.model.UuidPath
import dittotrace.model.compareNatural
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.PlacedSymbol
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.connectivity.Nets
import dittotrace.schematic.editing.EditSymbols
import dittotrace.schematic.editing.SharedByUnits
import dittotrace.schematic.editing.SymbolAttribute
import dittotrace.schematic.editing.SymbolSpot
import dittotrace.schematic.editing.SyncUnits
import dittotrace.schematic.editing.otherUnits

/** A pin of a part: its number, its name, and the net it is on, which is empty where it is on none. */
internal data class PartPin(val number: String, val name: String, val net: String)

/** What the panel of a part says about it. [placed] is the unit of it that was chosen. */
internal class ChosenPart(
    val key: PartKey,
    val reference: String,
    placed: Symbol,
    /** The pins of all of its units that are on a sheet. */
    val pins: List<PartPin>,
    /** The paths under which the board can know it: one for each of its units. */
    val onBoard: Set<UuidPath>,
    /** Its symbol as the sheet has it. */
    val drawn: LibrarySymbol?,
) {
    private val makers = placed.fields.find { field -> MAKERS.any { it.equals(field.name, ignoreCase = true) } }
    val value: String = placed.field(FieldKind.VALUE)?.text.orEmpty()
    val symbol: LibraryId = placed.source
    val footprint: String = placed.field(FieldKind.FOOTPRINT)?.text.orEmpty()

    /** The name of the field that says who makes it. */
    val makerField: String = makers?.name ?: MAKERS.first()
    val maker: String = makers?.text.orEmpty()

    /** The address of its datasheet, or null where it names none on the web. */
    val datasheet: String? = placed.field(FieldKind.DATASHEET)?.text?.trim()?.takeIf {
        it.startsWith("https://") || it.startsWith("http://")
    }
    val isInPartsList: Boolean = !placed.attributes.isExcludedFromParts
    val isFitted: Boolean = !placed.attributes.isNotFitted
    val isLocked: Boolean = placed.isLocked
}

/** The part that [key] names, or null where that is gone. */
internal fun Schematic.part(key: PartKey, nets: Nets): ChosenPart? {
    val placed = placed(key) ?: return null
    val symbols = PlacedSymbols(this)
    val units = listOf(placed) + symbols.otherUnits(placed)
    return ChosenPart(
        key,
        symbols.reference(placed, withUnit = false),
        placed.symbol,
        units.flatMap { it.pins(nets) }.distinct().sortedWith { a, b -> compareNatural(a.number, b.number) },
        // A board leaves out the first step, which is the same for all sheets.
        units.mapTo(HashSet()) { UuidPath(it.place.path.steps.drop(1)) + it.symbol.id },
        fileAt(placed.place)?.librarySymbol(placed.symbol),
    )
}

/** Where all units of the part that [key] names are, by the paths of their files. */
internal fun Schematic.unitsOf(key: PartKey): Map<String, Set<Int>> {
    val placed = placed(key) ?: return emptyMap()
    val units = (listOf(placed) + PlacedSymbols(this).otherUnits(placed)).groupBy({ it.place.file }, { it.symbol.id })
    return files.mapNotNull { (path, file) ->
        units[path]?.let { ids -> path to file.items.handles.asList().filterTo(HashSet()) { file.items[it].id in ids } }
    }.toMap()
}

private fun Schematic.placed(key: PartKey): PlacedSymbol? {
    val place = hierarchy.places.find { it.path == key.sheet } ?: return null
    val symbol = fileAt(place)?.items?.find(key.item) as? Symbol ?: return null
    return PlacedSymbol(place, symbol)
}

private fun PlacedSymbol.pins(nets: Nets): List<PartPin> {
    val wiring = nets.sheet(place.path)?.wiring ?: return emptyList()
    return wiring.pinsOf(symbol.id).mapNotNull { at ->
        val item = wiring.items[at]
        val pin = item.pin ?: return@mapNotNull null
        PartPin(pin.number, pin.name, nets.netOf(place.path, item.id)?.name.orEmpty())
    }
}

/** This with other [texts] or [attributes] of the part that [key] names, and of its other units. Null where nothing may change. */
internal fun Schematic.withPart(
    key: PartKey,
    texts: Map<String, String> = emptyMap(),
    attributes: Map<SymbolAttribute, Boolean> = emptyMap(),
): Schematic? {
    val placed = placed(key) ?: return null
    val edited = EditSymbols(setOf(SymbolSpot(placed.place.file ?: return null, key.item)), texts, attributes).applyTo(this)
    val own = (edited as? Outcome.Done)?.design ?: return null
    val shared = setOf(SharedByUnits.VALUE, SharedByUnits.FIELDS, SharedByUnits.ATTRIBUTES)
    return (SyncUnits(key.sheet, placed.symbol.id, shared = shared).applyTo(own) as? Outcome.Done)?.design
}

/** What the field for the maker of a part is called, the usual name first. */
private val MAKERS = listOf("Manufacturer", "Manufacturer_Name", "Mfr", "Maker")
