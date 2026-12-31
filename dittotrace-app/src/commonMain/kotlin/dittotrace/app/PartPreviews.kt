package dittotrace.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Footprint
import dittotrace.board.FootprintField
import dittotrace.board.view.BoardTexts
import dittotrace.board.view.BoardView
import dittotrace.geometry.Point
import dittotrace.geometry.Transform
import dittotrace.model.Layer
import dittotrace.model.Table
import dittotrace.painting.BoardPainting
import dittotrace.painting.BoardType
import dittotrace.painting.FlatEye
import dittotrace.painting.FlatMesh
import dittotrace.painting.FlatPainting
import dittotrace.painting.Showing
import dittotrace.schematic.LibrarySymbol

/** What [symbol] looks like. */
@Composable
internal fun SymbolPreview(symbol: LibrarySymbol?, modifier: Modifier = Modifier) = Preview(modifier) {
    symbol?.let { remember(it) { it.drawn() } }?.let { Drawn(it, FlatEye.SHEET_UNITS) }
}

/** What [footprint] looks like, for a part that is [called] so. The name it had where it came from is not shown. */
@Composable
internal fun FootprintPreview(footprint: Footprint?, modifier: Modifier = Modifier, called: String = "") = Preview(modifier) {
    footprint?.let { remember(it, called) { it.drawn(called) } }?.let { Drawn(it, FlatEye.BOARD_UNITS) }
}

@Composable
private fun Preview(modifier: Modifier, content: @Composable () -> Unit) = Box(
    modifier.height(PREVIEW).border(1.dp, Ditto.colors.line, RoundedCornerShape(8.dp)).padding(1.dp),
    Alignment.Center,
) { CompositionLocalProvider(LocalIsOverPicture provides true) { content() } }

private val PREVIEW = 112.dp

/** Something small with all its triangles, and what it covers. */
private class Drawing(val painting: FlatPainting, val triangles: FlatMesh, val box: dittotrace.geometry.Box)

@Composable
private fun Drawn(drawing: Drawing, units: Double) = FlatView(
    FlatPicture(drawing.painting, drawing.triangles),
    remember(drawing) { FlatSight() },
    Modifier.fillMaxSize(),
    hand = StillHand,
) { width, height -> FlatEye.around(drawing.box, width, height, units = units) }

/** Does nothing. */
internal object StillHand : FlatHand {
    override fun press(at: Point, how: Pressing) = Unit
}

/** This symbol alone on a sheet. */
private fun LibrarySymbol.drawn(): Drawing? {
    val schematic = emptySchematic()
    val path = schematic.files.keys.single()
    val made = NewOnSheet(schematic, path).symbol(this, Point.ZERO).schematic ?: return null
    val sheet = OpenSchematic.of(made).run { sheet(this.schematic.hierarchy.places.first().path) } ?: return null
    return Drawing(sheet.painting, sheet.painting.triangles(), sheet.painting.box)
}

private val ASSEMBLY = setOf(Layer.FRONT_FABRICATION, Layer.BACK_FABRICATION)

/** This footprint alone on a board, [called] so. */
private fun Footprint.drawn(called: String): Drawing {
    val named = fields.map { if (it.name == FootprintField.REFERENCE) it.withValue(called) else it }
    val view = BoardView(BoardTexts(Board(Table.of(listOf(copy(transform = Transform(), fields = named)))), ComputerClock))
    val showing = Showing(colours = LayerTints.OF_COMPUTER.colours)
    // Without lines for assembly, the room it needs tells most of its size.
    val hasBody = drawings.any { (it as? BoardShape)?.layer in ASSEMBLY }
    return BoardPainting(view).let {
        Drawing(it, it.triangles(showing.with(BoardType.COURTYARDS, isShown = !hasBody)), view.box)
    }
}
