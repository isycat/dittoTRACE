package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.schematic.Label
import dittotrace.schematic.Sheet
import dittotrace.schematic.Symbol

/** Over the panel of what is chosen, which has words. */
internal val SheetNames.heading: String
    get() = when (chosen) {
        is Label -> "Name"
        is Sheet -> "Sheet"
        is Symbol -> "Power"
        else -> "Text"
    }

/** What stands before [heading]. */
internal val SheetNames.icon: ImageVector
    get() = when (chosen) {
        is Label -> SheetIcons.Name
        is Sheet -> DittoIcons.AccountTree
        is Symbol -> SheetIcons.Power
        else -> ToolIcons.Text
    }

/** What the chosen name, sheet, power symbol or text says. */
@Composable
internal fun SheetWords(tools: SheetTools, document: DesignDocument) = PropertyRows {
    val names = tools.names
    val isLocked = tools.edits.isLocked
    val focus = remember { FocusRequester() }
    val name = if (names.chosen is Symbol) "Net" else names.heading.takeIf { it == "Text" } ?: "Name"
    PropertyRow(name) {
        Field(names.words.orEmpty(), names::write, name, Modifier.weight(1f).focusRequester(focus), enabled = !isLocked, selection = {
            TextRange(0, it.length)
        })
    }
    // What was just put on the sheet is typed at once.
    if (tools.newName != null && tools.newName == names.chosen?.id) {
        LaunchedEffect(Unit) {
            focus.requestFocus()
            tools.newName = null
        }
    }
    for (pin in names.sheetPins) {
        key(pin.id) {
            PropertyRow("Pin") {
                Field(pin.name, { names.namePin(pin, it) }, "Name of the pin", Modifier.weight(1f), enabled = !isLocked)
                IconButton(DittoIcons.Delete, "Delete this pin", { names.removePin(pin) }, enabled = !isLocked, why = "the sheet is locked")
            }
        }
    }
    LockedRow(isLocked, document)
}

/** Which net the next symbol for power is for: one of those that the design has or that are usual, or any other. */
@Composable
internal fun PowerPanel(tools: SheetTools) {
    PropertyRows {
        PropertyRow("Net") { Field(tools.power, { if (it.isNotBlank()) tools.power = it.trim() }, "Net", Modifier.weight(1f)) }
    }
    Tree(
        items = tools.names.powerNets().map { TreeItem(it, it, icon = SheetIcons.Power) },
        chosen = setOf(tools.power),
        onChoose = { chosen -> chosen.firstOrNull()?.let { tools.power = it } },
        ordered = false,
        letters = false,
    )
}
