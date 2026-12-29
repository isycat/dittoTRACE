package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SwitchRow
import dittotrace.project.withSchematic
import dittotrace.schematic.FieldKind
import dittotrace.schematic.editing.SymbolAttribute

/** The parts among what is chosen on the sheet, each once with however many of its units. */
internal fun SheetChoice.partsOf(open: OpenSchematic): List<ChosenPart> {
    val chosen = items
    if (chosen.size < 2) return emptyList()
    val path = sheet?.view?.path ?: return emptyList()
    return open.parts[path].orEmpty().filter { it.key.item in chosen }.mapNotNull { open.part(it.key) }.distinctBy { it.reference }
}

/** What the [parts] that are chosen together have in common. What is changed here changes for all of them. */
@Composable
internal fun SeveralOnSheet(parts: List<ChosenPart>, document: DesignDocument) {
    document.shelf.Kept()
    val isFree = parts.none { it.isLocked }
    val edit = { name: String, texts: Map<String, String>, attributes: Map<SymbolAttribute, Boolean> ->
        document.changeParts(parts.map { it.key }, name, texts, attributes)
    }
    PropertyRows {
        val values = parts.map { it.value }.distinct()
        PropertyRow("Value") {
            Field(
                values.singleOrNull().orEmpty(),
                { edit("Change value", mapOf(FieldKind.VALUE.fixedName!! to it), emptyMap()) },
                "Value",
                Modifier.weight(1f),
                enabled = isFree,
                placeholder = many(values.size, "value").takeIf { values.size > 1 }.orEmpty(),
            )
        }
        val footprints = remember(parts) { parts.map { it.footprint }.distinct() }
        PropertyRow("Footprint") {
            FootprintField(
                footprints.singleOrNull(),
                { edit("Change footprint", mapOf(FieldKind.FOOTPRINT.fixedName!! to it), emptyMap()) },
                document.shelf,
                Modifier.weight(1f),
                enabled = isFree,
                placeholder = many(footprints.size, "footprint"),
            )
        }
        SwitchRow("In the parts list", parts.map { it.isInPartsList }.common(), {
            edit("In the parts list", emptyMap(), mapOf(SymbolAttribute.NOT_IN_PARTS to !it))
        }, enabled = isFree)
        SwitchRow("Fitted", parts.map { it.isFitted }.common(), {
            edit("Fitted", emptyMap(), mapOf(SymbolAttribute.NOT_FITTED to !it))
        }, enabled = isFree)
        SwitchRow("Locked", parts.map { it.isLocked }.common(), { document.sheetTools.edits.lock(it) })
    }
}

/** Changes all parts that [keys] name, as one step that can be undone by that [name]. */
internal fun DesignDocument.changeParts(
    keys: List<PartKey>,
    name: String,
    texts: Map<String, String>,
    attributes: Map<SymbolAttribute, Boolean>,
) {
    val before = project.loadSchematic() ?: return
    val after = keys.fold(before) { now, key -> now.withPart(key, texts, attributes) ?: now }
    if (after != before) change(name, project.withSchematic(after))
}
