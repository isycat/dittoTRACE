package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuItem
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
private val DRAWINGS = LayerRow("drawings", "Drawings", listOf(Layer.DRAWINGS))
private val OUTLINE = LayerRow("outline", "Board outline", listOf(Layer.EDGE_CUTS))

private fun sides(layers: List<Layer>) =
    layers.reversed().zip(listOf("Print", "Paste", "Mask")) { layer, name -> LayerRow("${layer.id}", name, listOf(layer)) }

/** The layers of a board with their colours. The eye of each hides it, and the lit one is worked on. */
@Composable
internal fun Layers(board: Board, sight: BoardSight) {
    var open by remember { mutableStateOf(emptySet<String>()) }
    val copper = remember(board.layers) {
        copperLayers(board.layers.copperCount).map { LayerRow("${it.id}", nameOf(it), listOf(it), board.useOf(it)) }
    }
    // Tables and dimensions are there, which nothing is made from.
    val hasDrawings = remember(board) { board.all<BoardItem>().any { it is LayerItem && it.layer == Layer.DRAWINGS } }
    val rows = (copper + FRONT + BACK + OUTLINE + listOfNotNull(DRAWINGS.takeIf { hasDrawings })).flatMap { row ->
        if (row.key in
            open
        ) {
            listOf(row) + row.parts
        } else {
            listOf(row)
        }
    }
    val byKey = rows.associateBy { it.key }
    Tree(
        items = rows.map { row ->
            TreeItem(
                key = row.key,
                name = row.name,
                level = if (rows.any { row in it.parts }) 1 else 0,
                icon = TraceIcons.Swatch,
                color = Color(sight.showing.colours[row.layers.last()] or OPAQUE),
                detail = row.detail,
                open = if (row.parts.isEmpty()) null else row.key in open,
                hidden = row.layers.all { it in sight.showing.hidden },
            )
        },
        chosen = rows.filter { it.layers.singleOrNull() == sight.layer }.mapTo(HashSet()) { it.key },
        onChoose = { keys -> keys.firstNotNullOfOrNull { byKey[it]?.layers?.singleOrNull() }?.let { sight.layer = it } },
        onOpen = { key, isOpen -> open = if (isOpen) open + key else open - key },
        onHide = { keys, isHidden -> sight.show(keys.flatMap { byKey[it]?.layers.orEmpty() }, !isHidden) },
        ordered = false,
        menu = { key ->
            val own = byKey[key]?.layers.orEmpty()
            val all = rows.flatMap { it.layers }
            own.singleOrNull()?.let { sight.layer = it }
            listOf(
                MenuItem("Show only this", DittoIcons.Visibility) {
                    sight.show(all, false)
                    sight.show(own, true)
                },
                MenuItem("Show the usual layers") { sight.showUsual() },
            )
        },
    )
}

internal fun nameOf(layer: Layer): String = when (layer) {
    Layer.FRONT_COPPER -> "Front copper"
    Layer.BACK_COPPER -> "Back copper"
    else -> "Inner ${layer.copperOrdinal}"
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
