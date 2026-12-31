package dittotrace.app

import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.model.UuidPath
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Group
import dittotrace.schematic.PlacedSymbol
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.editing.BaseReference
import dittotrace.schematic.editing.ChangeItems
import dittotrace.schematic.editing.baseReference
import dittotrace.schematic.editing.otherUnits
import dittotrace.schematic.editing.withReference

/** Gives the sheets and parts in the list of sheets other names. */
internal class RowNames(private val document: DesignDocument, private val choice: SheetChoice) {
    /** Calls what the row [key] stands for [text], or tells why not. */
    fun name(key: Any, text: String) {
        val schematic = document.project.loadSchematic() ?: return
        val name = text.trim()
        if (name.isEmpty()) return
        when (key) {
            is UuidPath -> nameSheet(schematic, key, name)
            is PartKey -> namePart(schematic, key, name)
            is GroupKey -> nameGroup(schematic, key, name)
            else -> choice.refusal = "This can't be renamed here"
        }
    }

    private fun nameSheet(schematic: Schematic, path: UuidPath, name: String) {
        val place = schematic.hierarchy[path]
        val sheet = place?.sheet
        val around = place?.parent
        val file = around?.file
        if (sheet == null || file == null) {
            choice.refusal = "The first sheet has the name of its file"
            return
        }
        val handle = schematic.fileAt(around)?.items?.run { handles.find { find(it)?.id == sheet.id } } ?: return
        val renamed = sheet.copy(fields = sheet.fields.map { if (it.kind == FieldKind.SHEET_NAME) it.withText(name) else it })
        val outcome = ChangeItems(file, mapOf(handle to renamed), Uuid.random()).applyTo(schematic)
        if (outcome is Outcome.Done) choice.keep("Change name", outcome.design)
    }

    private fun nameGroup(schematic: Schematic, key: GroupKey, name: String) {
        val place = schematic.hierarchy[key.sheet]
        val file = place?.file ?: return
        val group = schematic.fileAt(place)?.items?.find(key.item) as? Group ?: return
        if (group.name != name) choice.edit("Change name") { ChangeItems(file, mapOf(key.item to group.copy(name = name)), Uuid.random()) }
    }

    /** All units of a part get the name, as they are one part. */
    private fun namePart(schematic: Schematic, key: PartKey, name: String) {
        val symbols = PlacedSymbols(schematic)
        val place = schematic.hierarchy[key.sheet]
        val symbol = place?.let(schematic::fileAt)?.items?.find(key.item) as? Symbol ?: return
        val part = PlacedSymbol(place, symbol)
        when (val found = symbols.baseReference(part, name)) {
            is BaseReference.Found -> if (found.base != part.baseReference) nameUnits(symbols, part, found.base)
            is BaseReference.OfOtherSheet -> choice.refusal = "$name ends as the names on ${found.place.name} do"
        }
    }

    private fun nameUnits(symbols: PlacedSymbols, part: PlacedSymbol, base: String) {
        val units = listOf(part) + symbols.otherUnits(part)
        val own = units.mapTo(HashSet()) { it.symbol.id }
        if (symbols.all.any { it.baseReference == base && it.symbol.id !in own }) {
            choice.refusal = "There is a $base already"
            return
        }
        val named = units.fold(symbols.schematic) { now, unit ->
            val at = now.hierarchy[unit.place.path]
            val symbol = at?.let(now::fileAt)?.items?.items?.find { it.id == unit.symbol.id } as? Symbol
            if (at == null || symbol == null) now else now.withReference(PlacedSymbol(at, symbol), base).schematic
        }
        choice.keep("Change name", named)
    }
}
