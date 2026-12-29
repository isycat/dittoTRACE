package dittotrace.app

import dittotrace.geometry.Point
import dittotrace.schematic.FieldKind
import dittotrace.schematic.PlacedSymbol
import dittotrace.schematic.Symbol

/** All that is at [at] or up to [reach] away on the sheet, for the list of a press held still there, in the order of presses. */
internal fun SheetChoice.under(at: Point, reach: Int): List<Under> {
    val view = sheet?.view ?: return emptyList()
    return found(at, reach).map { handle ->
        val item = find(handle)
        val part = (item as? Symbol)?.takeIf { it.words == null }
        val number = part?.let { view.texts.symbols.reference(PlacedSymbol(view.place, it)) }?.takeIf { it.isNotEmpty() }
        Under(
            number ?: item.said,
            detail = part?.fields?.find { it.kind == FieldKind.VALUE }?.text.orEmpty(),
            around = Around(view.box(handle)),
        ) { adds -> choose(if (adds) items + handle else setOf(handle)) }
    }
}
