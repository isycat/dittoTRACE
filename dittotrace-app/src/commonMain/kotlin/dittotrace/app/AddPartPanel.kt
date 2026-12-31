package dittotrace.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.ditto3d.renderer.OverlayVertices
import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.view.BoardTexts
import dittotrace.board.view.BoardView
import dittotrace.geometry.Point
import dittotrace.geometry.Transform
import dittotrace.model.Table
import dittotrace.painting.BoardPainting
import dittotrace.painting.FlatEye
import dittotrace.painting.FlatPainting
import dittotrace.painting.Showing
import dittotrace.schematic.LibrarySymbol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Finds a part by its name or what it is, and says how it is added. */
@Composable
internal fun AddPartPanel(document: DesignDocument) {
    val tools = document.sheetTools
    val adder = tools.adder
    LaunchedEffect(document.project) {
        val board = document.openBoard?.view?.board
        adder.libraries = withContext(Dispatchers.Default) { PartLibraries.of(document.project, board) }
    }
    OneOffPanel(
        SheetKind.PART.title,
        onMain = adder::start,
        onCancel = tools::putAway,
        main = "Add part",
        icon = SheetIcons.Part,
        enabled = adder.symbol != null,
    ) {
        val libraries = adder.libraries
        SearchField(adder.search, { adder.search = it }, "Search parts")
        if (libraries == null) {
            LoadingMark(Modifier.align(Alignment.CenterHorizontally))
            return@OneOffPanel
        }
        Results(adder, libraries)
        val symbol = adder.symbol?.let(libraries.symbols::get) ?: return@OneOffPanel
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Preview(Modifier.weight(1f)) { remember(symbol) { symbol.drawn() }?.let { Drawn(it, FlatEye.SHEET_UNITS) } }
            val footprint = adder.footprint?.let(libraries.footprints::get)
            Preview(Modifier.weight(1f)) { footprint?.let { remember(it) { it.drawn() } }?.let { Drawn(it, FlatEye.BOARD_UNITS) } }
        }
        PropertyRows {
            PropertyRow("Footprint") {
                val fitting = remember(libraries, symbol) { libraries.footprintsFor(symbol.id) }
                SelectField(
                    fitting.map {
                        Option(it, it.name)
                    },
                    adder.footprint,
                    { adder.footprint = it },
                    "Footprint",
                    Modifier.weight(1f),
                )
            }
            PropertyRow("Name") {
                Field(adder.shownName, { adder.name = it.trim().takeIf(String::isNotEmpty) }, "Name", Modifier.weight(1f))
            }
            SwitchRow("Add another after", adder.addsAnother, { adder.addsAnother = it })
        }
    }
}

@Composable
private fun Results(adder: PartAdder, libraries: PartLibraries) {
    val found = remember(libraries, adder.search) { libraries.search(adder.search) }
    if (found.isEmpty()) {
        val none = if (libraries.symbols.isEmpty()) "This design has no libraries yet" else "Nothing found"
        EmptyState(none, Modifier.fillMaxWidth().padding(vertical = 12.dp))
    } else {
        Box(Modifier.fillMaxWidth().heightIn(max = RESULTS).verticalScroll(rememberScrollState())) {
            ItemList(
                found.map { ListItem(it.id, it.id.name, icon = SheetIcons.Part, about = it.inWords()) },
                adder.symbol,
                { id -> id?.let(adder::choose) },
            )
        }
    }
}

/** Four results are seen at once. */
private val RESULTS = 184.dp

@Composable
private fun Preview(modifier: Modifier, content: @Composable () -> Unit) = Box(
    modifier.height(PREVIEW).border(1.dp, Ditto.colors.line, RoundedCornerShape(8.dp)).padding(1.dp),
    Alignment.Center,
) { CompositionLocalProvider(LocalIsOverPicture provides true) { content() } }

private val PREVIEW = 112.dp

/** Something small with all its triangles, and what it covers. */
private class Drawing(val painting: FlatPainting, triangles: FloatArray, val box: dittotrace.geometry.Box) {
    val vertices = OverlayVertices(triangles, version = nextVersion())
}

@Composable
private fun Drawn(drawing: Drawing, units: Double) = FlatView(
    FlatPicture(drawing.painting, drawing.vertices),
    remember(drawing) { FlatSight() },
    Modifier.fillMaxSize(),
    hand = StillHand,
) { width, height -> FlatEye.around(drawing.box, width, height, units = units) }

/** Does nothing. */
private object StillHand : FlatHand {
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

/** This footprint alone on a board. */
private fun Footprint.drawn(): Drawing {
    val view = BoardView(BoardTexts(Board(Table.of(listOf(copy(transform = Transform())))), ComputerClock))
    return BoardPainting(view).let { Drawing(it, it.triangles(Showing()), view.box) }
}
