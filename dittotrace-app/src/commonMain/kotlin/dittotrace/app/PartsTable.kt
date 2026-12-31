package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.GroupedTabularList
import com.isycat.compose.ditto.MenuButton
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.Panel
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.TableColumn
import com.isycat.compose.ditto.TabularList
import com.isycat.compose.ditto.Text
import dittotrace.schematic.editing.SymbolAttribute
import toolkit.ui.OverWindow
import androidx.compose.runtime.key as keyed

/** The table with the filter over it, and what is picked in it at the right. */
@Composable
internal fun PartsTable(table: PartsDocument, modifier: Modifier) {
    table.design.shelf.Kept()
    val parts = table.parts
    val picked = parts.filter { it.key in table.picked }
    val leave = Modifier.escapeLeaves(table.picked.isNotEmpty()) { table.picked = emptySet() }
    Row(modifier.fillMaxSize().background(Ditto.colors.surface).then(leave)) {
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 28.dp, top = 20.dp, end = 28.dp)) {
            // Under the table, as rows leave their presses to what they stand in.
            Box(Modifier.matchParentSize().pointerInput(table) { detectTapGestures { table.picked = emptySet() } })
            Column(Modifier.widthIn(max = USUAL_WIDE + COLUMN_WIDE * table.columns.size)) {
                Heading(table, hasParts = parts.isNotEmpty())
                if (parts.isEmpty()) {
                    EmptyState("No parts yet", about = "Parts that are put on the schematic are listed here.")
                } else {
                    Filters(table)
                    Rows(table, parts)
                }
            }
        }
        if (picked.isNotEmpty()) {
            val title = picked.singleOrNull()?.reference ?: many(picked.size, "part")
            Panel(
                title,
                Modifier.width(320.dp).fillMaxHeight().background(Ditto.colors.surface),
                PartIcons.Part,
                Edge.Right,
            ) {
                // Fields of their own for each choice: parts with the same text would share what undo brings back.
                keyed(table.picked) { PickedParts(table, picked) }
            }
        }
    }
}

@Composable
private fun Heading(table: PartsDocument, hasParts: Boolean) = Row(
    Modifier.fillMaxWidth().padding(bottom = 10.dp).heightIn(min = 32.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text("Parts", Modifier.weight(1f).semantics { heading() }, Ditto.type.headline, Ditto.colors.onSurface)
    if (!hasParts) return@Row
    var isNaming by remember { mutableStateOf(false) }
    MenuButton("Add a column", DittoIcons.Add) {
        table.fields.map { field -> MenuItem(field, checked = field in table.columns) { table.turn(field) } } +
            listOf(MenuLine, MenuItem("New field…", DittoIcons.Edit) { isNaming = true })
    }
    if (isNaming) NewField(table) { isNaming = false }
}

/** Asks for the name of a field that no part has yet. It becomes a column, and each part has it once something is written there. */
@Composable
private fun NewField(table: PartsDocument, onClose: () -> Unit) {
    var draft by remember { mutableStateOf("") }
    val problem = table.fieldProblem(draft)

    fun add() {
        if (draft.isBlank() || problem != null) return
        table.turn(draft.trim())
        onClose()
    }
    OverWindow {
        Dialog(
            "New field",
            "Add field",
            { add() },
            onClose,
            enabled = draft.isNotBlank() && problem == null,
            why =
            problem ?: "The field needs a name",
        ) {
            NewName(draft, problem, { add() }) { draft = it }
        }
    }
}

@Composable
private fun Filters(table: PartsDocument) = Row(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(12.dp)) {
    SearchField(table.filter, { table.filter = it }, "Filter parts", Modifier.width(300.dp))
    SelectField(
        PartsGrouping.entries.map { Option(it, it.title) },
        table.grouping,
        { table.grouping = it },
        "Groups",
        Modifier.width(190.dp),
    )
}

@Composable
private fun Rows(table: PartsDocument, parts: List<TablePart>) {
    val groups = remember(parts, table.filter, table.grouping, table.columns) { table.groups(parts) }
    val columns = remember(table.columns) { columns(table.columns) }
    if (groups.isEmpty()) return EmptyState("No part matches “${table.filter.trim()}”")
    val pick: (Set<PartKey>) -> Unit = { table.picked = it }
    val menu: (TablePart) -> List<MenuEntry> = { part -> table.menuOf(part) }
    if (table.grouping == PartsGrouping.NONE) {
        val all = groups.single().rows
        TabularList(all, columns, { it.key }, table.picked, pick, Modifier.fillMaxSize(), table.state, table.design::showPart, menu = menu)
    } else {
        GroupedTabularList(groups, columns, { it.key }, table.picked, pick, Modifier.fillMaxSize(), table.state, {
            table.design.showPart(it)
        }, menu = menu)
    }
}

private fun PartsDocument.menuOf(part: TablePart): List<MenuEntry> {
    if (part.key !in picked) picked = setOf(part.key)
    val alike = parts.filter { it.group == part.group && it.value == part.value }
    return listOf(
        MenuItem("Show on the schematic", TraceIcons.Net) { design.showPart(part) },
        MenuItem("Select all like this", SheetIcons.Group, enabled = alike.size > 1, why = "No other part has this value") {
            picked = alike.mapTo(HashSet()) { it.key }
        },
    )
}

private fun columns(own: List<String>): List<TableColumn<TablePart>> = listOf(
    TableColumn<TablePart>("part", "Part", { it.reference }, 72.dp),
    TableColumn("value", "Value", { it.value }, 150.dp),
    TableColumn("footprint", "Footprint", { packageOf(it.footprint) }, 170.dp),
    TableColumn("maker", "Maker", { it[PartFact.MAKER] }, 150.dp),
    TableColumn("number", "Maker’s number", { it[PartFact.NUMBER] }, 190.dp),
) + own.map { field -> TableColumn("own $field", field, { it[field] }, COLUMN_WIDE) } + TableColumn(
    "fitted",
    "Fitted",
    { "" },
    70.dp,
    order = compareBy { !it.isFitted },
    icon = { if (it.isFitted) PartIcons.Ticked else PartIcons.Unticked },
)

/** What the picked [parts] have in common. What is changed here changes for all of them. */
@Composable
private fun PickedParts(table: PartsDocument, parts: List<TablePart>) = PropertyRows {
    val edits = remember(table.design.project, parts) { PartsEdits(table.design, parts) }
    val canChange = parts.any { !it.isLocked }

    @Composable
    fun Words(name: String, text: (TablePart) -> String, set: (String) -> Unit) = PropertyRow(name) {
        val all = parts.mapTo(HashSet(), text)
        Field(all.singleOrNull(), set, name, Modifier.weight(1f), if (all.size > 1) MIXED else "", enabled = canChange)
    }
    Words("Value", { it.value }) { edits.setValue(it) }
    PropertyRow("Footprint") {
        val used = parts.mapTo(HashSet()) { it.footprint }
        val shelf = table.design.shelf
        if (used.size == 1) {
            FootprintField(used.single(), { edits.setFootprint(it) }, shelf, Modifier.weight(1f), canChange)
        } else {
            val known = remember(shelf.libraries) { edits.footprints().map { Option("$it", it.name, detail = it.library) } }
            SelectField(known, null, { edits.setFootprint(it) }, "Footprint", Modifier.weight(1f), MIXED, canChange)
        }
    }
    Words("Maker", { it[PartFact.MAKER] }) { edits.set(PartFact.MAKER, it) }
    Words("Number", { it[PartFact.NUMBER] }) { edits.set(PartFact.NUMBER, it) }
    for (field in table.columns) Words(field, { it[field] }) { edits.set(field, it) }
    SwitchRow(LISTED, parts.map { it.isInPartsList }.distinct().singleOrNull(), {
        edits.mark(LISTED, SymbolAttribute.NOT_IN_PARTS, !it)
    }, enabled = canChange)
    SwitchRow("Fitted", parts.map { it.isFitted }.distinct().singleOrNull(), {
        edits.mark("Fitted", SymbolAttribute.NOT_FITTED, !it)
    }, enabled = canChange)
}

/** What a field says while the chosen things differ in it. */
internal const val MIXED = "Mixed"
private const val LISTED = "In the parts list"

/** The columns that are always there, with the room between them. */
private val USUAL_WIDE = 940.dp
private val COLUMN_WIDE = 150.dp
