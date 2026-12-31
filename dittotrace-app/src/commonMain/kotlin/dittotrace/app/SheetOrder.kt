package dittotrace.app

import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Command
import dittotrace.model.Uuid
import dittotrace.model.compareNatural
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Group
import dittotrace.schematic.Label
import dittotrace.schematic.Line
import dittotrace.schematic.Note
import dittotrace.schematic.Schematic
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

/** Puts what is chosen on a sheet in order, and finds more like it. */
internal class SheetOrder(private val document: DesignDocument, private val choice: SheetChoice) {
    private val items get() = choice.items
    private val open get() = choice.sheet

    val groups: Set<Int> get() = items.filterTo(HashSet()) { choice.find(it) is Group }

    fun lineUp(alignment: Alignment) = edit("Align") { AlignItems(it, items, alignment, seed = Uuid.random()) }

    fun bringToGrid() = edit("Align to grid") { AlignToGrid(it, items, Grid(Point(PITCH, PITCH)), seed = Uuid.random()) }

    /** Puts the middles of what is chosen at equal steps between the first and the last, as near as the grid allows. */
    fun space(isAcross: Boolean) = edit("Distribute") { path ->
        val view = open!!.view
        fun along(point: Point) = if (isAcross) point.x else point.y
        val middles = items.associateWith { along(view.box(it).center) }.entries.sortedBy { it.value }
        val first = middles.first().value
        val step = (middles.last().value - first) / (middles.size - 1.0)
        val moves = middles.mapIndexed { i, (item, middle) ->
            val way = (first + i * step).toInt() - middle
            item to SHEET_GRID.nearest(if (isAcross) Point(way, 0) else Point(0, way))
        }
        MoveItems(path, moves.toMap(), Uuid.random())
    }

    /** An edit that can bring things onto wires of other nets. */
    private fun edit(name: String, make: (path: String) -> Command<Schematic>) = document.sheetJoins.watch { choice.edit(name, make) }

    /** Makes a group of what is chosen, which is then chosen itself, or tells why not. */
    fun group() {
        val groups = groups
        val things = items - groups
        val file = open?.view?.file ?: return
        val why = when {
            things.size < 2 -> TWO_FIRST
            groups.any { file.wholeGroup(it).containsAll(items) } -> GROUP_ALREADY
            else -> null
        }
        choice.refusal = why
        if (why != null) return
        choice.edit("Group") { GroupItems(it, things, Uuid.random()) }
        if (choice.refusal == null) choice.choose(choice.items)
    }

    fun ungroup() {
        val groups = groups
        if (groups.isEmpty()) choice.refusal = GROUP_FIRST else choice.edit("Ungroup") { UngroupItems(it, groups, Uuid.random()) }
    }

    /** What the chosen part can have in common with others. */
    val traits: Set<ItemTrait> get() {
        val view = open?.view ?: return emptySet()
        return choice.chosen.firstOrNull()?.let { traitsOf(it, view.place).keys }.orEmpty()
    }

    fun chooseAlike(trait: ItemTrait) {
        val view = open?.view ?: return
        val first = ItemOnSheet(view.path, view.place.file ?: return, items.firstOrNull() ?: return)
        choice.choose(
            view.schematic.alike(first, setOf(ItemTrait.KIND, trait)).filter {
                it.place == view.path
            }.mapTo(HashSet()) { it.handle },
        )
    }
}
