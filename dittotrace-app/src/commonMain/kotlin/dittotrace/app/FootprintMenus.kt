package dittotrace.app

import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import dittotrace.board.Footprint
import dittotrace.footprint.checks.FootprintFault
import dittotrace.footprint.checks.InspectionWish
import dittotrace.footprint.checks.inspected
import dittotrace.footprints.Counting
import dittotrace.footprints.FootprintWish
import dittotrace.footprints.UsualParts
import dittotrace.footprints.footprint
import dittotrace.footprints.renumbered
import dittotrace.board.BoardShape
import dittotrace.board.constraints.asBoard
import dittotrace.board.constraints.madeOf
import dittotrace.model.Layer
import dittotrace.model.compareNatural
import dittotrace.painting.FlatEye

/** The menus over the footprint of the part in [document], and that which a right press opens on it. */
internal class FootprintMenus(private val document: PartDocument, private val tools: FootprintTools) {
    private val footprint: Footprint get() = document.footprint

    fun overView(): List<ViewMenu> = listOf(
        ViewMenu("Add", ToolIcons.Add, ::add),
        ViewMenu("Arrange", DittoIcons.GridView) { arrange() + listOf(choose(), beginRow()) + listOf(MenuLine, number(), grid()) },
        ViewMenu("Check", TraceIcons.Rules, ::check),
    )

    fun onChosen(): List<MenuEntry> = holding() + arrange() + listOf(choose(), beginRow(), MenuLine) + tools.copying.onChosen(tools::keysOf) +
        MenuItem("Delete", DittoIcons.Delete, tools.keysOf("delete"), deletes = true) { tools.delete() }

    /** What can hold the drawn shapes that are chosen, where nothing else is. */
    private fun holding(): List<MenuEntry> {
        val footprint = tools.document.footprint
        val shapes = footprint.drawings.filterIsInstance<BoardShape>().filter { it.id in tools.chosen }
        if (shapes.size != tools.chosen.size) return emptyList()
        return holdMenu(shapes, footprint.asBoard(), { }) { name, board -> tools.document.change(name, footprint.madeOf(board)) }
    }

    /** What the eye opens. */
    fun view(): List<MenuEntry> = listOf(
        shows("Print", Layer.FRONT_SILK),
        shows("Outline of the part", Layer.FRONT_FABRICATION),
        MenuItem("Room it needs", checked = tools.showing.hasCourtyards) {
            tools.showing = tools.showing.copy(hasCourtyards = !tools.showing.hasCourtyards)
        },
        shows("Mask", Layer.FRONT_MASK),
        shows("Paste", Layer.FRONT_PASTE),
        MenuItem("Distances", checked = tools.hasDistances) { tools.hasDistances = !tools.hasDistances },
        MenuLine,
        MenuItem("Show all of it") { tools.sight.eye = null },
    )

    private fun shows(name: String, layer: Layer): MenuItem {
        val hidden = tools.showing.hidden
        return MenuItem(name, checked = layer !in hidden) {
            tools.showing = tools.showing.copy(hidden = if (layer in hidden) hidden - layer else hidden + layer)
        }
    }

    private fun add(): List<MenuEntry> = FootprintPen.entries.filter { it != FootprintPen.MEASURE }.map { kind ->
        MenuItem(kind.title, kind.icon, tools.keysOf(kind).firstOrNull().orEmpty()) { tools.take(kind) }
    } + listOf(MenuLine, usual())

    /** The usual packages, by their families, to begin with instead of what is there. */
    private fun usual() = MenuItem("Usual package", PartIcons.Part, submenu = {
        UsualParts.all.keys.groupBy { name ->
            name.takeWhile { !it.isDigit() }.trim(' ', '-').ifEmpty { "Chip" }
        }.flatMap { (family, names) ->
            val items = names.sortedWith(::compareNatural).map { name -> MenuItem(name) { begin(name) } }
            if (items.size == 1) items else listOf(MenuItem(family, submenu = { items }))
        }
    })

    private fun begin(name: String) {
        val made = UsualParts.all.getValue(name).footprint(FootprintWish(name = footprint.source.name))
        document.change(name, made.copy(id = footprint.id, source = footprint.source))
        tools.sight.eye = null
    }

    private fun arrange(): List<MenuEntry> {
        val hasChosen = tools.chosen.isNotEmpty()
        return listOf(
            MenuItem("Turn", TraceIcons.Turn, tools.keysOf("turn"), enabled = hasChosen, why = NOTHING) { tools.turn() },
            MenuItem("Mirror", SheetIcons.Mirror, tools.keysOf("mirror"), enabled = hasChosen, why = NOTHING) { tools.mirror() },
        )
    }

    /** Chooses the rows that a pad is in, which are then changed as a whole. */
    private fun choose() = MenuItem("Choose its rows", TraceIcons.Alike, enabled = tools.rows.around != null, why = "Choose a pad first") {
        tools.rows.choose()
    }

    /** Makes a row of one pad, whose number of pads then stands in the panel. */
    private fun beginRow() =
        MenuItem("Make a row", DittoIcons.GridView, enabled = tools.rows.canBegin, why = "Choose one pad first", submenu = {
            listOf(MenuItem("Across") { tools.rows.begin(isAcross = true) }, MenuItem("Down") { tools.rows.begin(isAcross = false) })
        })

    /** Numbers the pads that are chosen, or all. */
    private fun number() = MenuItem(
        "Number the pads",
        TraceIcons.Number,
        enabled = footprint.pads.any { it.canHaveNumber },
        why = "There is no pad yet",
        submenu = {
            Counting.entries.map { way ->
                MenuItem(way.words) {
                    val pads = footprint.pads.map { it.id }.filterTo(HashSet()) { it in tools.chosen }
                    document.change("Number the pads", footprint.renumbered(way, only = pads.takeIf { it.size > 1 }))
                }
            }
        },
    )

    private fun grid() = MenuItem("Grid", submenu = {
        STEPS.map { step -> MenuItem(millimetres(step, FlatEye.BOARD_UNITS), checked = tools.step == step) { tools.step = step } }
    })

    /** Each fault that the footprint has. One is shown, or mended where that is known. */
    private fun check(): List<MenuEntry> {
        val pins = document.symbol.pins.mapTo(HashSet()) { it.number }.takeIf { document.hasSymbol && it.isNotEmpty() }
        val faults = footprint.inspected(InspectionWish(pins = pins))
        if (faults.isEmpty()) return listOf(MenuItem("No problems found", DittoIcons.Check, enabled = false))
        val shown = faults.take(MOST).map { fault ->
            val fix = fault.fix
            if (fix == null) {
                MenuItem(fault.inWords(), DittoIcons.Warning) { show(fault) }
            } else {
                MenuItem(fault.inWords(), DittoIcons.Warning, submenu = {
                    listOf(MenuItem(fix.title) { document.change(fix.title, fix.result) }, MenuItem("Show it") { show(fault) })
                })
            }
        }
        val more = faults.size - shown.size
        return if (more == 0) shown else shown + MenuItem("And $more more", enabled = false)
    }

    private fun show(fault: FootprintFault) {
        val there = footprint.things.mapTo(HashSet()) { it.id }
        tools.chosen = fault.ids.filterTo(HashSet()) { it in there }
        tools.sight.lookAt(fault.at)
    }

    private companion object {
        const val NOTHING = "Nothing is chosen"

        /** The most faults that the menu lists. */
        const val MOST = 12
        val STEPS = listOf(1_270_000, 1_000_000, 500_000, 250_000, 100_000, 50_000, 10_000)
    }
}

private fun FootprintFault.inWords(): String = text.ifEmpty { kind.title }

private val Counting.words: String get() = when (this) {
    Counting.AROUND -> "Around, down the left side first"
    Counting.AROUND_CLOCKWISE -> "Around, down the right side first"
    Counting.BY_ROW -> "By rows"
    Counting.BY_ROW_FROM_RIGHT -> "By rows, from the right"
    Counting.BY_COLUMN -> "By columns"
    Counting.LETTER_AND_NUMBER -> "Letter and number"
}
