package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import dittotrace.project.withSchematic
import dittotrace.schematic.FieldKind
import dittotrace.schematic.editing.SymbolAttribute

/** What a part of the schematic is, and which nets its pins are on. */
@Composable
internal fun PartPanel(part: ChosenPart, document: DesignDocument) {
    document.shelf.Kept()
    PropertyRows {
        Editable("Value", part.value, FieldKind.VALUE.fixedName!!, part, document)
        PropertyRow("Symbol") { SymbolField(part, document, Modifier.weight(1f)) }
        PropertyRow("Footprint") {
            FootprintField(part.footprint, {
                document.changePart(part.key, "Change footprint", texts = mapOf(FieldKind.FOOTPRINT.fixedName!! to it))
            }, document.shelf, Modifier.weight(1f), enabled = !part.isLocked)
        }
        Editable("Maker", part.maker, part.makerField, part, document)
        Switchable("In the parts list", part.isInPartsList, SymbolAttribute.NOT_IN_PARTS, part, document)
        Switchable("Fitted", part.isFitted, SymbolAttribute.NOT_FITTED, part, document)
        LibraryRow(part, document)
        LockedRow(part.isLocked, document)
    }
    Section("Pins") {
        for (pin in part.pins) PinRow(pin)
    }
}

/** Says why nothing about what is chosen on a sheet can be changed, and lets go of the lock. There is no such row while there is none. */
@Composable
internal fun LockedRow(isLocked: Boolean, document: DesignDocument) {
    if (isLocked) SwitchRow("Locked", true, { document.sheetTools.edits.lock(it) })
}

/** Opens the datasheet of [part] in the browser, where it has one. */
@Composable
internal fun DatasheetButton(part: ChosenPart) {
    val address = part.datasheet ?: return
    val browser = LocalUriHandler.current
    IconButton(DittoIcons.OpenInNew, "Open the datasheet", { browser.openUri(address) }, size = IconSize.Small, bare = true)
}

@Composable
private fun Editable(name: String, text: String, field: String, part: ChosenPart, document: DesignDocument) = PropertyRow(name) {
    Field(
        text,
        { document.changePart(part.key, "Change ${name.lowercase()}", texts = mapOf(field to it)) },
        name,
        Modifier.weight(1f),
        enabled = !part.isLocked,
    )
}

/** A switch for the opposite of [left], as a part is marked by what it is left out of. */
@Composable
private fun Switchable(name: String, isOn: Boolean, left: SymbolAttribute, part: ChosenPart, document: DesignDocument) = SwitchRow(
    name,
    isOn,
    { document.changePart(part.key, name, attributes = mapOf(left to !it)) },
    enabled = !part.isLocked,
)

@Composable
private fun PinRow(pin: PartPin) = Row(
    Modifier.fillMaxWidth().heightIn(min = Ditto.sizes.control),
    Arrangement.spacedBy(8.dp),
    Alignment.CenterVertically,
) {
    Text(pin.number, Modifier.width(NUMBER), color = Ditto.quietInk)
    Text(pin.name, Modifier.weight(1f))
    // The name that a pin on its own gives its net says only that nothing is there.
    val net = pin.net.removePrefix("/").takeUnless { it.substringAfterLast('/').startsWith("unconnected-(") }.orEmpty()
    Text(net, color = Ditto.quietInk)
}

private val NUMBER = 32.dp

/** Changes the part that [key] names, as one step that can be undone by that [name]. */
internal fun DesignDocument.changePart(
    key: PartKey,
    name: String,
    texts: Map<String, String> = emptyMap(),
    attributes: Map<SymbolAttribute, Boolean> = emptyMap(),
) {
    val before = project.loadSchematic() ?: return
    val after = before.withPart(key, texts, attributes) ?: return
    if (after != before) change(name, project.withSchematic(after))
}
