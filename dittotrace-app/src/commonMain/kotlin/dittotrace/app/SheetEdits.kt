package dittotrace.app

import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.model.compareNatural
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Group
import dittotrace.schematic.Label
import dittotrace.schematic.Line
import dittotrace.schematic.Note
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.Sheet
import dittotrace.schematic.Symbol
import dittotrace.schematic.SymbolOrientation
import dittotrace.schematic.TextBox
import dittotrace.schematic.editing.AddSheetPins
import dittotrace.schematic.editing.AlignItems
import dittotrace.schematic.editing.AlignToGrid
import dittotrace.schematic.editing.Alignment
import dittotrace.schematic.editing.BreakWires
import dittotrace.schematic.editing.ChangeItems
import dittotrace.schematic.editing.ChangeTextKind
import dittotrace.schematic.editing.DeleteItems
import dittotrace.schematic.editing.Grid
import dittotrace.schematic.editing.GroupItems
import dittotrace.schematic.editing.ItemOnSheet
import dittotrace.schematic.editing.ItemTrait
import dittotrace.schematic.editing.MoveItems
import dittotrace.schematic.editing.NumberingResult
import dittotrace.schematic.editing.OldNumbers
import dittotrace.schematic.editing.PlaceFields
import dittotrace.schematic.editing.TextKind
import dittotrace.schematic.editing.TurnItems
import dittotrace.schematic.editing.UngroupItems
import dittotrace.schematic.editing.alike
import dittotrace.schematic.editing.traitsOf
import dittotrace.schematic.editing.withNumbers
import dittotrace.schematic.renamed

/** What the menus and keys do to what is chosen on a sheet. */
internal class SheetEdits(private val document: DesignDocument, private val choice: SheetChoice) {
    private val items get() = choice.items
    private val open get() = choice.sheet

    val isLocked: Boolean get() = choice.chosen.any { it.isLocked }

    fun delete() = choice.edit("Delete") { DeleteItems(it, items, Uuid.random()) }

    /** Opens the part that is chosen, as it is drawn in the design. */
    fun editPart() {
        val part = choice.chosen.firstNotNullOfOrNull { it as? Symbol } ?: return
        val symbol = open?.view?.file?.librarySymbol(part)?.takeIf { !it.isPower } ?: return
        PartDocument.open(document, symbol.copy(id = part.source))
    }

    fun turn() = turn("Turn", SymbolOrientation.TURN_90)

    /** Swaps left and right, or top and bottom. */
    fun mirror(isSideways: Boolean) = turn(
        if (isSideways) "Flip sideways" else "Flip upside down",
        if (isSideways) SymbolOrientation.MIRROR_Y else SymbolOrientation.MIRROR_X,
    )

    private fun turn(name: String, by: SymbolOrientation) = document.sheetJoins.watch {
        choice.edit(name) { TurnItems(it, items, by, center(), Uuid.random()) }
    }

    /** One thing turns about its own place, and several about their middle on the grid. */
    private fun center(): Point {
        val alone = choice.chosen.singleOrNull()?.ownPlace
        val view = open?.view ?: return Point.ZERO
        return alone ?: SHEET_GRID.nearest(items.fold(Box.EMPTY) { box, item -> box.merged(view.box(item)) }.center)
    }

    fun lock(isLocked: Boolean) = choice.edit(if (isLocked) "Lock" else "Unlock") { path ->
        ChangeItems(
            path,
            items.mapNotNull { handle ->
                choice.find(handle)?.let { handle to it.renamed(it.id, isLocked) }
            }.toMap(),
            Uuid.random(),
        )
    }

    fun placeTexts() = choice.edit("Place its texts") { path ->
        PlaceFields(
            path,
            items.filterTo(HashSet()) {
                choice.find(it).run { this is Symbol || this is Sheet || this is Label }
            },
            Uuid.random(),
        )
    }

    fun breakAt(at: Point) = choice.edit("Break the wire") { path ->
        val line = choice.chosen.firstOrNull() as? Line
        BreakWires(path, line?.placeNear(SHEET_GRID.nearest(at)) ?: at, Uuid.random())
    }

    fun addPins() = choice.edit("Add its pins") { AddSheetPins(it, items.first(), Uuid.random()) }

    /** Goes into the sheet that is chosen. */
    fun enter() {
        val view = open?.view ?: return
        val sheet = choice.chosen.firstOrNull() as? Sheet ?: return
        document.sheets.path = view.path + sheet.id
    }
}

private fun Line.placeNear(p: Point) = if (start.x == end.x) Point(start.x, p.y) else Point(p.x, if (start.y == end.y) start.y else p.y)

/** What [handle] names on the sheet in the view, or null. */
internal fun SheetChoice.find(handle: Int): SchematicItem? = sheet?.view?.file?.items?.find(handle)

private val SchematicItem.ownPlace: Point? get() = when (this) {
    is Symbol -> at
    is Label -> at
    is Note -> at
    else -> null
}
