package dittotrace.app

import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.FloatingMenu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import dittotrace.geometry.Point
import dittotrace.schematic.Label
import dittotrace.schematic.Line
import dittotrace.schematic.Sheet
import dittotrace.schematic.Symbol
import dittotrace.schematic.editing.Alignment
import dittotrace.schematic.editing.ItemTrait
import dittotrace.schematic.editing.TextKind

/** The menus over the schematic of [document], and those that a right press opens on it. */
internal class SheetMenus(private val document: DesignDocument) {
    private val tools get() = document.sheetTools
    private val choice get() = tools.choice
    private val edits get() = tools.edits
    private val order get() = tools.order
    private val naming get() = tools.names

    /** What stands beside the choice of the side: each menu with its name and icon. */
    fun overView(): List<FloatingMenu> = listOf(
        FloatingMenu("Add", ToolIcons.Add, entries = ::add),
        FloatingMenu("Names", SheetIcons.Name, entries = ::names),
        FloatingMenu("Arrange", DittoIcons.GridView, entries = ::arrange),
        FloatingMenu("Check", TraceIcons.Rules, entries = ::check),
    )

    private fun add(): List<MenuEntry> = listOf(put(SheetKind.TEXT_BOX), put(SheetKind.TABLE))

    private fun check(): List<MenuEntry> {
        val problems = document.sheetProblems
        return listOf(
            MenuItem("Find problems", TraceIcons.Rules, checked = problems.isOn) {
                problems.isOn = !problems.isOn
                problems.choose(null)
            },
            MenuItem(
                "Match schematic and board",
                RulesIcons.Update,
                enabled = document.board != null,
                why = "This design has no board yet",
            ) { document.inStep.open() },
            MenuItem(
                "Show allowed problems again",
                DittoIcons.RestartAlt,
                enabled = document.project.head.accepted.isNotEmpty(),
                why = "No problem is allowed",
            ) { problems.allowNone() },
        )
    }

    private fun put(kind: SheetKind) = MenuItem(kind.title, kind.icon) { tools.take(kind) }

    private fun names(): List<MenuEntry> = listOf(
        MenuItem(SheetKind.NAME.title, SheetKind.NAME.icon, tools.keysOf("name")) { tools.take(SheetKind.NAME) },
        put(SheetKind.NAME_EVERYWHERE),
        put(SheetKind.NAME_ABOVE),
        MenuLine,
        reaches(),
        MenuItem("Find and replace", SheetIcons.Replace, tools.keysOf("replace")) { tools.startReplace() },
        MenuItem("Number the parts", TraceIcons.Number, submenu = {
            listOf(
                MenuItem("Those without a number") {
                    naming.number(again = false)
                },
                MenuItem("All of them again") { naming.number(again = true) },
            )
        }),
    )

    /** How far the chosen names reach. */
    private fun reaches() = MenuItem(
        "Scope",
        TraceIcons.Net,
        enabled = naming.labels.isNotEmpty(),
        why = "Select a name first",
        submenu = {
            val kinds = naming.labels.mapTo(HashSet()) { it.kind }
            REACHES.map { (kind, name) -> MenuItem(name, checked = kinds.singleOrNull() == kind.first) { naming.change(kind.second) } }
        },
    )

    private fun arrange(): List<MenuEntry> {
        val count = choice.items.size
        val groups = order.groups
        return listOf(
            MenuItem("Align", DittoIcons.AlignHorizontalLeft, enabled = count > 1, why = "Select two or more things first", submenu = {
                EDGES.map { (edge, name) -> MenuItem(name) { order.lineUp(edge) } }
            }),
            MenuItem("Distribute", TraceIcons.Space, enabled = count > 2, why = "Select three or more things first", submenu = {
                listOf(MenuItem("Across") { order.space(isAcross = true) }, MenuItem("Down") { order.space(isAcross = false) })
            }),
            MenuItem("Align to grid", SheetIcons.OnGrid, enabled = count > 0, why = FIRST) { order.bringToGrid() },
            turn(),
            flip(),
            if (groups.isEmpty()) {
                MenuItem("Group", SheetIcons.Group, tools.keysOf("nets.group"), enabled = count > 1, why = TWO_FIRST) { order.group() }
            } else {
                MenuItem("Ungroup", SheetIcons.Group, tools.keysOf("nets.ungroup")) { order.ungroup() }
            },
        )
    }

    private fun turn() = MenuItem("Rotate", TraceIcons.Turn, tools.keysOf("turn"), enabled = choice.items.isNotEmpty(), why = FIRST) {
        edits.turn()
    }

    private fun flip() = MenuItem("Flip", SheetIcons.Mirror, enabled = choice.items.isNotEmpty(), why = FIRST, submenu = {
        listOf(MenuItem("Sideways") { edits.mirror(isSideways = true) }, MenuItem("Upside down") { edits.mirror(isSideways = false) })
    })

    /** What a right press at [at] offers for what is chosen, which is what it was on. */
    fun onChosen(at: Point): List<MenuEntry> {
        val locked = edits.isLocked
        val first = when (val item = choice.chosen.firstOrNull() ?: return emptyList()) {
            is Symbol -> listOf(
                MenuItem(EDIT_PART, DittoIcons.Edit, tools.keysOf("part.edit")) { edits.editPart() },
                turn(),
                flip(),
                texts(),
                saveBlock(document),
                alike(),
            )
            is Sheet -> listOf(
                MenuItem("Open this sheet", DittoIcons.OpenInNew) { edits.enter() },
                MenuItem("Add its pins", SheetIcons.SheetPin) { edits.addPins() },
                texts(),
            )
            is Label -> listOf(turn(), reaches(), alike())
            is Line -> listOfNotNull(
                MenuItem("Break here", DittoIcons.ContentCut) { edits.breakAt(at) }.takeIf { item.kind != Line.Kind.NOTE },
            )
            else -> listOf(turn())
        }
        return first + listOf(
            MenuItem(if (locked) "Unlock" else "Lock", DittoIcons.Lock, tools.keysOf("lock")) { edits.lock(!locked) },
            MenuLine,
        ) + tools.copying.onChosen(tools::keysOf) + listOf(
            MenuLine,
            MenuItem("Delete", DittoIcons.Delete, tools.keysOf("delete"), deletes = true) { edits.delete() },
        )
    }

    /**
     * What a right press on the part [key] offers in the list of sheets, where a press chooses it first. The view shows
     * another sheet only later, so all but opening the part waits until its sheet is there.
     */
    fun onPart(open: OpenSchematic, key: PartKey): List<MenuEntry> {
        if (choice.sheet?.view?.path == key.sheet) return onChosen(Point.ZERO)
        val symbol = open.symbol(key) ?: return emptyList()
        return listOf(MenuItem(EDIT_PART, DittoIcons.Edit, tools.keysOf("part.edit")) { PartDocument.open(document, symbol) })
    }

    private fun texts() = MenuItem("Place its texts", SheetIcons.TidyTexts) { edits.placeTexts() }

    private fun alike() = MenuItem("Select all like this", TraceIcons.Alike, submenu = {
        order.traits.mapNotNull { trait -> ALIKE[trait]?.let { MenuItem(it) { order.chooseAlike(trait) } } }
    })

    private companion object {
        const val FIRST = "Select something first"
        val EDGES = listOf(
            Alignment.LEFT to "Left edges",
            Alignment.CENTER to "Horizontal centres",
            Alignment.RIGHT to "Right edges",
            Alignment.TOP to "Top edges",
            Alignment.MIDDLE to "Vertical centres",
            Alignment.BOTTOM to "Bottom edges",
        )
        val REACHES = listOf(
            (Label.Kind.LOCAL to TextKind.LOCAL) to "On this sheet",
            (Label.Kind.GLOBAL to TextKind.GLOBAL) to "On all sheets",
            (Label.Kind.HIERARCHICAL to TextKind.HIERARCHICAL) to "On the sheet above too",
        )
        val ALIKE = mapOf(
            ItemTrait.VALUE to "Same value",
            ItemTrait.FOOTPRINT to "Same footprint",
            ItemTrait.LIBRARY_SYMBOL to "Same symbol",
            ItemTrait.PREFIX to "Same letter",
            ItemTrait.LABEL to "Same name",
        )
    }
}

/** What the eye of a schematic opens. */
internal fun sheetViewMenu(document: DesignDocument): List<MenuEntry> {
    val sheets = document.sheets
    val showing = sheets.showing
    fun switch(name: String, isOn: Boolean, change: (Boolean) -> Unit) = MenuItem(name, checked = isOn) { change(!isOn) }
    return listOf(
        switch("Pin numbers", showing.hasPinNumbers) { sheets.showing = showing.copy(hasPinNumbers = it) },
        switch("Net names", showing.hasNetNames) { sheets.showing = showing.copy(hasNetNames = it) },
        switch("Values", showing.hasValues) { sheets.showing = showing.copy(hasValues = it) },
        switch("Footprint names", showing.hasFootprintNames) { sheets.showing = showing.copy(hasFootprintNames = it) },
        backgroundItem(document.wishes),
        switch("Second view", document.small.isOpen) { document.small.isOpen = it },
    )
}
