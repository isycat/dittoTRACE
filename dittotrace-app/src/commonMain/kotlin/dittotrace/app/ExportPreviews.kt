package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.TableColumn
import com.isycat.compose.ditto.TabularList
import com.isycat.compose.ditto.Text
import com.isycat.ditto3d.renderer.OverlayVertices
import dittotrace.export.ExportKind
import dittotrace.export.ExportPurpose
import dittotrace.export.LayerKind
import dittotrace.model.Layer
import dittotrace.painting.FlatEye
import dittotrace.painting.Showing

/** One layer of the board by itself, and what turns to the others that are made. */
@Composable
internal fun LayerPreview(asked: Exporting, modifier: Modifier = Modifier) = Column(modifier.width(226.dp), Arrangement.spacedBy(8.dp)) {
    val open = asked.exportable?.open ?: return@Column
    val board = open.view.board
    val chosen = asked.choices.settings.layers
    val layers = remember(board, chosen) {
        val made = LayerKind.layers(board, chosen)
        ORDER.flatMap { kind -> LayerKind.layers(board, setOf(kind)).let { of -> (0 until Layer.COUNT).map(::Layer).filter { it in of } } }
            .filter { it in made }.sortedBy { if (it.isCopper) open.painting.copper.indexOf(it) else Int.MAX_VALUE }
    }
    var shown by remember { mutableStateOf(Layer.FRONT_COPPER) }
    val at = layers.indexOf(shown).coerceAtLeast(0)
    val layer = layers.getOrNull(at)
    Box(Modifier.size(226.dp, 182.dp).background(Ditto.colors.surfaceLowest, RoundedCornerShape(12.dp)).padding(8.dp)) {
        if (layer != null) CompositionLocalProvider(LocalIsOverPicture provides true) { OneLayer(open, layer) }
    }
    if (layer == null) return@Column
    fun turn(by: Int) {
        shown = layers[(at + by + layers.size) % layers.size]
    }
    Row(Modifier.align(Alignment.CenterHorizontally), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        IconButton(DittoIcons.KeyboardArrowLeft, "Layer before", { turn(-1) })
        Text("${nameOf(layer)}, ${at + 1} of ${layers.size}", style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant)
        IconButton(DittoIcons.KeyboardArrowRight, "Next layer", { turn(1) })
    }
}

private val ORDER = listOf(LayerKind.COPPER, LayerKind.MASK, LayerKind.PRINT, LayerKind.PASTE, LayerKind.OUTLINE)

@Composable
private fun OneLayer(open: OpenBoard, layer: Layer) {
    val vertices = remember(open, layer) {
        val others = (0 until Layer.COUNT).map(::Layer).filterTo(HashSet()) { it != layer && it != Layer.EDGE_CUTS }
        OverlayVertices(
            open.painting.triangles(Showing(hidden = others, colours = LayerTints.OF_COMPUTER.colours, dims = false)),
            version = nextVersion(),
        )
    }
    FlatView(
        FlatPicture(open.painting, vertices),
        remember(open) {
            FlatSight()
        },
        Modifier.fillMaxSize(),
        hand = StillHand,
    ) { width, height ->
        FlatEye.around(open.view.box, width, height, units = FlatEye.BOARD_UNITS)
    }
}

/** What is to buy, as the file will have it. */
@Composable
internal fun ListedPartsTable(parts: List<ListedParts>, modifier: Modifier = Modifier) {
    val columns = remember {
        listOf(
            TableColumn<ListedParts>("count", "Count", { "${it.count}" }, 64.dp, numeric = true),
            TableColumn("value", "Value", { it.value }, 128.dp),
            TableColumn("parts", "Parts", { it.names }, 300.dp),
            TableColumn("package", "Package", { it.size }, 110.dp),
        )
    }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    TabularList(parts, columns, { it.names }, picked, { picked = it }, modifier)
}

/** What the file or files of these [kinds] have in them, for the rows of the whole set. */
internal fun Exporting.inWords(kinds: Set<ExportKind>): String {
    val plan = fullPlan ?: return ""
    val settings = choices.settings
    return when {
        ExportKind.GERBERS in kinds -> {
            val count = plan.files.count { it.purpose == ExportPurpose.FABRICATION }
            val gerber = if (settings.gerbers.plot.format.isExtended) "X2" else "X1"
            "${many(count, "file")}, $gerber and ${if (settings.drills.excellon == null) "Gerber drills" else "Excellon"}"
        }
        ExportKind.PARTS_LIST in kinds ->
            "${many(plan.partCount, "part")}, ${many(plan.parts.size, "line")}, ${if (settings.parts.isWorkbook) "XLSX" else "CSV"}"
        ExportKind.PLACEMENT in kinds -> {
            val sides = settings.placement.choice.run {
                when {
                    hasFront && hasBack -> "Front and back"
                    hasFront -> "Front"
                    else -> "Back"
                }
            }
            "$sides, ${if (settings.placement.isTable) "CSV" else "text"}"
        }
        ExportKind.DRAWING_FOR_MAKING in kinds -> "PDF, ${ExportPage.DRAWING.about.replaceFirstChar(Char::lowercase)}"
        else -> ExportPage.MODEL.about
    }
}
