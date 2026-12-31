package dittotrace.app

import dittotrace.drawing.covers
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.painting.FlatMesh
import dittotrace.painting.SheetPainting
import dittotrace.schematic.Field
import dittotrace.schematic.LibraryGraphic
import dittotrace.schematic.LibraryItem
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.LibraryText
import dittotrace.schematic.Symbol
import dittotrace.schematic.SymbolOrientation
import dittotrace.schematic.editing.AddItems
import dittotrace.schematic.editing.SheetDraft
import dittotrace.schematic.extent
import dittotrace.schematic.fieldExtent
import dittotrace.schematic.placed as movedBy

/**
 * One unit of a symbol, ready to be looked at. Each of its items is on the sheet as a symbol of its own, so that it can be
 * lit alone. Hidden pins are drawn too, as they can be changed.
 */
internal class SymbolDrawing private constructor(val painting: SheetPainting, private val handles: Map<Int, Int>) {
    /** The triangles, with the items at the places [chosen] lit. */
    fun triangles(chosen: Set<Int>): FlatMesh = painting.triangles(chosen.mapNotNullTo(HashSet(), handles::get))

    companion object {
        fun of(symbol: LibrarySymbol, unit: Int): SymbolDrawing? {
            val empty = emptySchematic()
            val (path, file) = empty.files.entries.single()
            val draft = SheetDraft(file, Uuid.random())
            fun placed(library: LibrarySymbol, fields: List<Field> = emptyList()): Symbol {
                draft.keep(library)
                return Symbol(id = Uuid.random(), source = library.id, at = Point.ZERO, unit = unit, fields = fields)
            }
            val bare = symbol.copy(fields = emptyList(), items = emptyList(), parent = null, power = null)
            val items = symbol.itemsIn(unit).associateWith { index ->
                placed(bare.copy(id = LibraryId(ITEM, "$index"), items = listOf(symbol.items[index].seen())))
            } + symbol.textsSeen().associateWith { key -> placed(bare.copy(id = LibraryId(ITEM, "$key")), listOf(symbol.fields[-1 - key])) }
            val added = AddItems(path, items.values.toList(), Uuid.random()).applyTo(empty.withFile(path, draft.done())) as? Outcome.Done
            val open = added?.design?.let { OpenSchematic.of(it) } ?: return null
            val sheet = open.sheet(open.schematic.hierarchy.places.first().path) ?: return null
            val handles = items.mapNotNull { (index, item) -> sheet.view.file.handleOf(item.id)?.let { index to it } }.toMap()
            return SymbolDrawing(sheet.painting, handles)
        }

        private fun LibraryItem.seen() = if (this is LibraryPin) copy(isVisible = true) else this

        private const val ITEM = "part"
    }
}

/** The places of the items that [unit] is drawn from in the usual body style. */
internal fun LibrarySymbol.itemsIn(unit: Int): List<Int> =
    items.indices.filter { (items[it].unit == 0 || items[it].unit == unit) && items[it].bodyStyle <= 1 }

/** Stand for its texts that are seen among the places of its items: -1 for the first of its fields, -2 for the next and so on. */
internal fun LibrarySymbol.textsSeen(): List<Int> = fields.indices.filter { fields[it].isVisible && !fields[it].isPrivate }.map { -1 - it }

/** The box around the item or text at [index], also of a pin that is hidden. */
internal fun LibrarySymbol.boxOf(index: Int): Box {
    if (index < 0) return fields[-1 - index].let { fieldExtent(it, it.text) }
    val item = items[index].let { if (it is LibraryPin) it.copy(isVisible = true) else it }
    return copy(items = listOf(item)).extent(maxOf(item.unit, 1), maxOf(item.bodyStyle, 1))
}

/** Whether the figure at [index] has a line or fill at [at], or up to [reach] away. A pin or text has them in all of its box. */
internal fun LibrarySymbol.isDrawnAt(index: Int, at: Point, reach: Int): Boolean =
    (items.getOrNull(index) as? LibraryGraphic)?.graphic?.covers(at, reach, CURVE_ERROR) ?: true

/** How far a curve may be from the lines that stand for it. */
private const val CURVE_ERROR = 200

/** The items at the places [chosen] turned by [turn] around the point of the [grid] that is nearest to their middle, and moved by [way]. */
internal fun LibrarySymbol.placed(chosen: Set<Int>, way: Point, turn: SymbolOrientation, grid: (Point) -> Point): LibrarySymbol {
    val middle = grid(chosen.fold(Box.EMPTY) { all, each -> all.merged(boxOf(each)) }.center)
    val by = middle - turn.apply(middle) + way
    val texts = fields.mapIndexed { i, field ->
        val moved = if (-1 - i in chosen) LibraryText(field.content, field.at).movedBy(turn, by) as LibraryText else return@mapIndexed field
        field.copy(content = moved.content, at = moved.at)
    }
    return mapped(chosen) { it.movedBy(turn, by) }.copy(fields = texts)
}

/** This with what [change] makes of the items at the places [chosen]. */
internal fun LibrarySymbol.mapped(chosen: Set<Int>, change: (LibraryItem) -> LibraryItem): LibrarySymbol =
    copy(items = items.mapIndexed { index, item -> if (index in chosen) change(item) else item })
