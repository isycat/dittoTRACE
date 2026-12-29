package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.LayerItem
import dittotrace.board.Track
import dittotrace.board.Zone
import dittotrace.model.Layer
import dittotrace.painting.Showing
import dittotrace.painting.copperLayers

/** A row of the panel: one layer, or what lies on one side of the board. */
private class LayerRow(
    val key: String,
    val name: String,
    val layers: List<Layer>,
    val detail: String = "",
    val parts: List<LayerRow> = emptyList(),
)

private val FRONT = LayerRow("front", "Front", Showing.ON_FRONT, "print, mask, paste", sides(Showing.ON_FRONT))
private val BACK = LayerRow("back", "Back", Showing.ON_BACK, "print, mask, paste", sides(Showing.ON_BACK))
private val OUTLINE = LayerRow("outline", "Board outline", listOf(Layer.EDGE_CUTS))

private fun sides(layers: List<Layer>) =
    layers.reversed().zip(listOf("Print", "Paste", "Mask")) { layer, name -> LayerRow("${layer.id}", name, listOf(layer)) }

/** This colour, or a darker one where it couldn't be told from a light panel. */
private fun Color.onLight(): Color = if (luminance() > HALF) lerp(this, Color.Black, DARKER) else this

private const val HALF = 0.5f
private const val DARKER = 0.35f

/** The layers of a board with their colours. The eye of each hides it, and the lit one is worked on. */
@Composable
internal fun Layers(board: Board, sight: BoardSight) {
    var open by remember { mutableStateOf(emptySet<String>()) }
    val copper = remember(board.layers) {
        copperLayers(board.layers.copperCount).map { LayerRow("${it.id}", nameOf(it), listOf(it), board.useOf(it)) }
    }
    var filter by remember { mutableStateOf("") }
    var tinted by remember { mutableStateOf<Layer?>(null) }
    val wanted = filter.trim()
    if (copper.size > MANY_LAYERS) SearchField(filter, { filter = it }, "Filter layers")
    val rows = shownOf(copper + FRONT + BACK + OUTLINE, open, wanted)
    val isLight = Ditto.colors.surface.luminance() > HALF
    if (rows.isEmpty()) return EmptyState("No layer is called $wanted")
    val byKey = rows.associateBy { it.key }
    Box {
        Tree(
            items = rows.map { row ->
                TreeItem(
                    key = row.key,
                    name = row.name,
                    level = if (rows.any { row in it.parts }) 1 else 0,
                    icon = TraceIcons.Swatch,
                    color = Color(sight.showing.colours[row.layers.last()] or OPAQUE).let { if (isLight) it.onLight() else it },
                    detail = row.detail,
                    open = if (row.parts.isEmpty()) null else row.key in open,
                    hidden = row.layers.all { it in sight.showing.hidden },
                )
            },
            chosen = rows.filter { it.layers.singleOrNull() == sight.layer }.mapTo(HashSet()) { it.key },
            onChoose = { keys -> keys.firstNotNullOfOrNull { byKey[it]?.layers?.singleOrNull() }?.let { sight.layer = it } },
            onOpen = { key, isOpen -> open = if (isOpen) open + key else open - key },
            onEnter = { key -> tinted = byKey[key]?.layers?.singleOrNull()?.takeIf { it.isCopper } },
            onHide = { keys, isHidden -> sight.show(keys.flatMap { byKey[it]?.layers.orEmpty() }, !isHidden) },
            ordered = false,
            menu = { key ->
                val own = byKey[key]?.layers.orEmpty()
                own.singleOrNull()?.let { sight.layer = it }
                menuOf(own, rows.flatMap { it.layers }, sight) { tinted = it }
            },
            letters = false,
        )
        // In one place with the rows, as beside them it would move them.
        tinted?.let { TintPicker(it, sight.tints) { tinted = null } }
    }
}

/** Those of [all] that are found by what is [wanted], and what lies in the ones that are [open] or searched. */
private fun shownOf(all: List<LayerRow>, open: Set<String>, wanted: String): List<LayerRow> {
    if (wanted.isEmpty()) return all.flatMap { if (it.key in open) listOf(it) + it.parts else listOf(it) }
    return all.flatMap {
        listOf(it) + it.parts
    }.filter { row -> listOf(row.name, row.detail).any { it.contains(wanted, ignoreCase = true) } }
}

/** What can be done with the layers [own] of a row among [all]. */
private fun menuOf(own: List<Layer>, all: List<Layer>, sight: BoardSight, onTint: (Layer) -> Unit): List<MenuItem> = listOfNotNull(
    MenuItem("Show only this", DittoIcons.Visibility) {
        sight.show(all, false)
        sight.show(own, true)
    },
    MenuItem("Show the usual layers") { sight.showUsual() },
    own.singleOrNull()?.takeIf { it.isCopper }?.let { layer -> MenuItem("Change the colour", TraceIcons.Layers) { onTint(layer) } },
)

/** A board with more copper layers than this has a field to find them by. */
internal const val MANY_LAYERS = 8

internal fun nameOf(layer: Layer): String = when (layer) {
    Layer.FRONT_COPPER -> "Front copper"
    Layer.BACK_COPPER -> "Back copper"
    Layer.FRONT_SILK -> "Front print"
    Layer.BACK_SILK -> "Back print"
    Layer.FRONT_MASK -> "Front mask"
    Layer.BACK_MASK -> "Back mask"
    Layer.FRONT_PASTE -> "Front paste"
    Layer.BACK_PASTE -> "Back paste"
    Layer.EDGE_CUTS -> "Board outline"
    Layer.DRAWINGS -> "Drawings"
    Layer.COMMENTS -> "Comments"
    Layer.MARGIN -> "Margin"
    Layer.FRONT_COURTYARD -> "Front courtyard"
    Layer.BACK_COURTYARD -> "Back courtyard"
    Layer.FRONT_FABRICATION -> "Front assembly"
    Layer.BACK_FABRICATION -> "Back assembly"
    Layer.FRONT_ADHESIVE -> "Front glue"
    Layer.BACK_ADHESIVE -> "Back glue"
    else -> if (layer.isCopper) "Inner ${layer.copperOrdinal}" else layer.fileName
}

/** What a copper layer is for: the net that fills it, or else what the board calls its use. */
private fun Board.useOf(layer: Layer): String {
    val areas = all<Zone>().filter { layer in it.layers && it.rule == null }.map { it.net }.distinct().toList()
    val hasTracks = all<Track>().any { layer in it.layers }
    val name = areas.singleOrNull()?.takeIf { !hasTracks }?.let { nets[it].name.removePrefix("/") }.orEmpty()
    return when {
        name.equals("GND", ignoreCase = true) -> "ground"
        name.isNotEmpty() -> name
        else -> layers.use(layer).name.lowercase()
    }
}
