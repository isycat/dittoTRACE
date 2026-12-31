package dittotrace.app

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.NameLook
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import dittotrace.board.ItemKey
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PadItem
import dittotrace.geometry.Box
import dittotrace.painting.FlatEye

/** The variants of the design. */
internal fun variantPanels(document: DesignDocument): List<PanelSpec> {
    val variants = document.variants.takeIf { it.isShown } ?: return emptyList()
    return listOf(
        PanelSpec(VARIANTS, "Variants", onRename = null, actions = {
            IconButton(DittoIcons.Add, "Add a variant", { variants.isNaming = true })
        }) { VariantList(variants) },
    )
}

/** What differs in the variant that is looked at. */
internal fun variantPanel(document: DesignDocument): PanelSpec? {
    val variants = document.variants.takeIf { it.isShown } ?: return null
    val chosen = variants.chosen.ifEmpty { return null }
    return PanelSpec(VARIANT, chosen, onRename = { variants.rename(chosen, it) }) { VariantParts(variants) }
}

/** Stands for the name of the one that is being made. */
private const val NEW = "\u0000"

@Composable
private fun VariantList(variants: Variants) {
    var renaming by remember { mutableStateOf<String?>(null) }
    val rows = listOf("") + variants.names + listOfNotNull(NEW.takeIf { variants.isNaming })
    ItemList(
        rows.map { name ->
            val words = when (name) {
                "" -> "Full board"
                NEW -> ""
                else -> name
            }
            ListItem(name, words, icon = StepIcons.Board, about = variants.about(name))
        },
        picked = variants.chosen.takeIf { !variants.isNaming },
        modifier = Modifier.renameKey(variants.chosen.isNotEmpty()) { renaming = variants.chosen },
        onPick = { name -> if (name != null && name != NEW) variants.chosen = name },
        menu = { name -> if (name.isEmpty() || name == NEW) emptyList() else menuOf(variants, name) { renaming = name } },
        naming = NEW.takeIf { variants.isNaming } ?: renaming,
        onName = { name, new ->
            renaming = null
            if (name == NEW) {
                variants.add(new.orEmpty())
            } else if (new != null) {
                variants.rename(name, new)
            }
        },
        oneColumn = true,
    )
}

private fun Variants.about(name: String): String = when (name) {
    NEW -> "As the full board"
    "" -> parts("").count { !it.isFitted }.let { if (it == 0) "Every part fitted" else "${many(it, "part")} not fitted" }
    else -> differing(parts(name).count { it.differs })
}

private fun differing(count: Int): String = when (count) {
    0 -> "As the full board"
    1 -> "1 part differs"
    else -> "$count parts differ"
}

private fun menuOf(variants: Variants, name: String, onRename: () -> Unit): List<MenuEntry> {
    val reason = variants.reasonToKeep(name)
    return listOf(
        MenuItem("Rename", DittoIcons.Edit, keys = "F2", onClick = onRename),
        MenuItem("Duplicate", DittoIcons.ContentCopy) { variants.copy(name) },
        MenuItem("Remove", DittoIcons.Delete, enabled = reason == null, why = reason.orEmpty(), deletes = true) { variants.remove(name) },
    )
}

@Composable
private fun ColumnScope.VariantParts(variants: Variants) {
    var search by remember(variants.chosen) { mutableStateOf("") }
    SearchField(search, { search = it }, "Find a part to change")
    val wanted = search.trim()
    val rows = variants.parts().filter { part ->
        if (wanted.isEmpty()) part.differs || part.handle == variants.part else part.isFoundBy(wanted)
    }.take(MOST)
    if (rows.isEmpty()) return EmptyState(if (wanted.isEmpty()) "It is as the full board" else "No part found")
    ItemList(
        rows.map { row ->
            ListItem(
                row.handle,
                row.part.reference,
                look = NameLook.Strong,
                field = {
                    Text(row.part.value, Modifier.weight(1f), color = Ditto.colors.onSurfaceVariant)
                    Text(row.inWords, color = if (row.isFitted) Ditto.colors.onSurface else Ditto.colors.warning)
                },
                settings = { PartSettings(variants, row) },
            )
        },
        picked = variants.part,
        onPick = { variants.part = it },
        oneColumn = true,
    )
}

private fun VariedPart.isFoundBy(words: String) =
    part.reference.contains(words, ignoreCase = true) || part.value.contains(words, ignoreCase = true)

/** What the variant that is looked at has other for the part [handle], in the panel of that. Nothing while the full board is looked at. */
@Composable
internal fun PartInVariant(document: DesignDocument, handle: Int) {
    val variants = document.variants.takeIf { it.isShown && it.chosen.isNotEmpty() } ?: return
    val row = variants.parts().find { it.handle == handle } ?: return
    Section("In ${variants.chosen}") { PartSettings(variants, row) }
}

@Composable
private fun PartSettings(variants: Variants, row: VariedPart) = PropertyRows {
    val onBoard = if (row.isFittedElse) "fitted" else "not fitted"
    SwitchRow(
        "Fitted",
        row.isFitted,
        { variants.fit(row, it) },
        changed = onBoard.takeIf { row.isFitted != row.isFittedElse },
        onBack = { variants.fit(row, row.isFittedElse) },
        back = "Back to the full board\u2019s",
    )
    PropertyRow(
        "Value",
        changed = row.part.value.takeIf { it != row.value },
        onBack = { variants.setValue(row, row.part.value) },
        back = "Back to the full board\u2019s",
    ) {
        Field(row.value, { variants.setValue(row, it) }, "Value", Modifier.weight(1f))
    }
}

/** How many parts are listed at once. */
private const val MOST = 100

/** Crosses out the parts that the variant leaves off, and frames the one whose settings are open. */
internal fun DrawScope.drawVariant(document: DesignDocument, eye: FlatEye, amber: Color, accent: Color) {
    val variants = document.variants.takeIf { it.isShown } ?: return
    val open = document.openBoard ?: return
    val part = variants.part.takeIf { variants.chosen.isNotEmpty() }
    for (one in variants.parts()) {
        if (one.isFitted && one.handle != part) continue
        val box = (open.view[ItemKey(one.handle)] as? FootprintItem)?.body ?: continue
        val (a, b) = at(box.origin, eye) to at(box.end, eye)
        if (!one.isFitted) {
            drawLine(amber, a, b, 2.dp.toPx(), StrokeCap.Round)
            drawLine(amber, Offset(a.x, b.y), Offset(b.x, a.y), 2.dp.toPx(), StrokeCap.Round)
        }
        if (one.handle == part) drawFrame(a, b, accent)
    }
}

/** The room that its pads take, or all of it where it has none. */
private val FootprintItem.body: Box get() = pads.map(PadItem::box).reduceOrNull(Box::merged) ?: box
