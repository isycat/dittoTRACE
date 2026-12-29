package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ActionBar
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Fact
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.StatusLine
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.renderer.OverlayVertices
import dittotrace.geometry.Point
import dittotrace.model.UuidPath
import dittotrace.painting.FlatEye
import dittotrace.schematic.SheetPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dittotrace.geometry.Box as Extent

/** What is still being worked out ([isDone] false), or came to [value]. */
internal class Worked<T>(val isDone: Boolean, val value: T?)

/** The schematic of [document], once it is read. */
@Composable
internal fun openSchematic(document: DesignDocument): Worked<OpenSchematic> {
    val project = document.project
    val opened by produceState(Worked<OpenSchematic>(false, null), project) {
        value = Worked(true, withContext(Dispatchers.Default) { OpenSchematic.of(project) })
    }
    return opened
}

/** The sheet that is in the view, or null where there is none. */
internal fun OpenSchematic.placeShown(sights: SheetSights): SheetPlace? =
    schematic.hierarchy.places.run { find { it.path == sights.path } ?: firstOrNull() }

/** The schematic of [document] over the whole window, one sheet at a time, with what floats over it. */
@Composable
internal fun SchematicScreen(document: DesignDocument, modifier: Modifier) {
    val opened = openSchematic(document)
    Box(modifier.fillMaxSize().background(Ditto.colors.surface)) {
        val open = opened.value
        when {
            open != null -> Schematic(open, document)
            opened.isDone -> EmptyState("This design has no schematic yet", Modifier.align(Alignment.Center))
            else -> LoadingMark(Modifier.align(Alignment.Center))
        }
    }
}

/** The sheet at [place], seen by [eyes], under the hand of the tools where it [takesTools]. The part that is chosen on it is lit on the board. */
@Composable
internal fun BoxScope.ShownSheet(open: OpenSchematic, place: SheetPlace, document: DesignDocument, eyes: FlatSight, takesTools: Boolean) {
    val sheets = document.sheets
    // The sheet as it was stays until it is read again after an edit.
    LaunchedEffect(open, place.path) {
        val read = withContext(Dispatchers.Default) { open.sheet(place.path)?.also { it.painting.triangles() } }
        sheets.nets = open
        sheets.read = read
        if (document.sheetTools.choice.carried == null) sheets.follow(document.project.loadSchematic())
    }
    LaunchedEffect(document.project) { sheets.follow(document.project.loadSchematic()) }
    val shown = sheets.shown?.takeIf { it.view.path == place.path }
    if (shown == null) {
        LoadingMark(Modifier.align(Alignment.Center))
    } else {
        FlatSheet(shown, document, eyes, takesTools)
    }
    val sight = sheets[place.path]
    val part = remember(open, sight.part) { sight.part?.let(open::part) }
    LaunchedEffect(part) { sheets.lit = part }
}

@Composable
private fun BoxScope.Schematic(open: OpenSchematic, document: DesignDocument) {
    val places = open.schematic.hierarchy.places
    val place = open.placeShown(document.sheets) ?: return
    val sight = document.sheets[place.path]
    val tools = document.sheetTools
    ShownSheet(open, place, document, sight, takesTools = true)
    ViewEye(Modifier.align(Alignment.BottomEnd).padding(8.dp)) { sheetViewMenu(document) }
    val what = listOfNotNull(
        tools.choice.refusal,
        tools.adder.symbol?.name?.takeIf { tools.pen?.kind == SheetKind.PART } ?: chosenInWords(document, sight),
    )
    val where = "${place.name}, page ${place.number} of ${places.size}"
    val facts = what + where + listOfNotNull(sight.eye?.let { "${it.percent}%" })
    StatusLine(listOf(Fact(facts.joinToString(" \u00b7 "))), emptyList(), Modifier.align(Alignment.BottomStart), onView = true)
    val part = remember(open, sight.part) { sight.part?.let(open::part) }
    val panels = listOf(
        PanelSpec(SHEETS, "Sheets", onRename = null) { Sheets(open, document.sheets, place) },
        PanelSpec(NETS, "Nets", onRename = null) { Nets(open.netNames) },
    )
    val right = when {
        tools.pen?.kind == SheetKind.POWER -> PanelSpec(POWER, SheetKind.POWER.title, onRename = null) { PowerPanel(tools) }
        part != null -> PanelSpec(PART, part.reference, onRename = null) { PartPanel(part, document) }
        tools.names.words != null -> PanelSpec(SHEET_WORDS, tools.names.heading, onRename = null) {
            SheetWords(tools.names, tools.edits.isLocked)
        }
        else -> null
    }
    val adds = tools.pen?.kind == SheetKind.PART
    PanelArea(
        document.sheetPanels,
        panels + listOfNotNull(right.takeIf { !adds }),
        oneOff = if (adds) ({ AddPartPanel(document) }) else null,
    )
    ActionBar(tools.bar(), tools.place, Modifier.fillMaxSize())
}

/** What is chosen: a part by its name, which the board shows too, and else how many things there are. */
private fun chosenInWords(document: DesignDocument, sight: SheetSight): String? {
    val part = sight.chosenPart
    return when {
        part != null -> if (document.board == null) "$part chosen" else "$part chosen, lit on the board too"
        sight.chosen.isEmpty() -> null
        else -> if (sight.chosen.size == 1) "1 thing chosen" else "${sight.chosen.size} things chosen"
    }
}

/** A sheet seen straight on, with what is being drawn on it. */
@Composable
private fun FlatSheet(sheet: OpenSheet, document: DesignDocument, eyes: FlatSight, takesTools: Boolean) {
    val sight = document.sheets[sheet.view.path]
    val showing = document.sheets.showing
    val triangles = remember(sheet, sight.chosen, showing) {
        OverlayVertices(sheet.painting.triangles(sight.chosen, showing), version = nextVersion())
    }
    val accent = Ditto.colors.primary
    val tools = document.sheetTools
    FlatView(
        FlatPicture(sheet.painting, triangles),
        eyes,
        Modifier.fillMaxSize(),
        hand = if (takesTools) tools else remember(document) { SmallSheetHand(document, eyes) },
        over = { eye ->
            tools.pen?.let { drawWay(it, eye, accent) }
            tools.adder.outline?.let { drawOutline(it, eye, accent) }
            tools.choice.frame?.let { (from, to) -> drawFrame(at(from, eye), at(to, eye), accent) }
        },
    ) { width, height -> FlatEye.around(sheet.area, width, height, units = FlatEye.SHEET_UNITS) }
}

/** In the small view a press chooses, and nothing else is done. */
private class SmallSheetHand(private val document: DesignDocument, private val eyes: FlatSight) : FlatHand {
    override fun press(at: Point, how: Pressing) =
        document.sheetTools.choice.press(at, (REACH * (eyes.eye?.scale ?: 0.0) * FlatEye.SHEET_UNITS).toInt(), how.adds, how.next)
}

/** How many pixels off a thing a press in the small view still chooses it. */
private const val REACH = 4

/** What the first look shows: all that is on the sheet, or a part of an empty one that is large enough for a few parts. */
private val OpenSheet.area: Extent get() = view.extent.takeIf { !it.isEmpty } ?: Extent(0, 0, EMPTY_WIDTH, EMPTY_HEIGHT)

private const val EMPTY_WIDTH = 120 * PITCH
private const val EMPTY_HEIGHT = 80 * PITCH

/** Draws a dashed line around the part that hangs on the pointer. */
private fun DrawScope.drawOutline(box: Extent, eye: FlatEye, accent: Color) {
    val room = 6.dp.toPx()
    val (from, to) = at(box.origin, eye) to at(box.end, eye)
    val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    val size = Size(to.x - from.x + 2 * room, to.y - from.y + 2 * room)
    drawRect(accent, from - Offset(room, room), size, style = Stroke(1.dp.toPx(), pathEffect = dashes))
}

/** Draws the corners that were pressed for something new, on to the pointer. */
private fun DrawScope.drawWay(pen: SheetPen, eye: FlatEye, accent: Color) {
    val places = pen.way.map { at(it, eye) }
    if (pen.kind.shape == PenShape.BOX && places.size > 1) {
        drawFrame(places.first(), places.last(), accent)
    } else {
        drawPoints(places, PointMode.Polygon, accent, 2.dp.toPx(), StrokeCap.Round)
    }
    places.lastOrNull()?.let { drawCircle(accent, 4.dp.toPx(), it) }
}

/** The design as a tree: its sheets with the parts on them, or all that a search finds, the nets too. */
@Composable
private fun Sheets(open: OpenSchematic, sights: SheetSights, shown: SheetPlace) {
    val places = open.schematic.hierarchy.places
    var search by remember { mutableStateOf("") }
    var folded by remember { mutableStateOf(emptySet<UuidPath>()) }
    SearchField(search, { search = it }, "Find a part, net or sheet")
    val wanted = search.trim()
    val items = remember(open, wanted, folded) {
        if (wanted.isEmpty()) {
            inTree(places).filter { place -> place.upward.drop(1).none { it.path in folded } }.flatMap { place ->
                val level = place.upward.count() - 1
                val parts = open.parts[place.path].orEmpty()
                val isOpen = place.path !in folded
                val row = TreeItem<Any>(place.path, place.name, level, detail = "page ${place.page}", open = isOpen)
                listOf(row) + if (isOpen) parts.map { it.row(level + 1) } else emptyList()
            }
        } else {
            places.filter {
                it.name.contains(wanted, ignoreCase = true)
            }.map { TreeItem<Any>(it.path, it.name, detail = "page ${it.page}") } +
                open.parts.values.flatten().filter { it.isFoundBy(wanted) }.map { it.row(0) } +
                open.netNames.filter {
                    it.contains(wanted, ignoreCase = true)
                }.map { TreeItem<Any>(it, it.removePrefix("/"), detail = "net") }
        }
    }
    val lit = sights[shown.path].part
    Tree(
        items = items,
        chosen = setOf(lit ?: shown.path),
        onChoose = { chosen ->
            when (val key = chosen.firstOrNull()) {
                is UuidPath -> sights.path = key
                is PartKey -> {
                    sights.path = key.sheet
                    sights[key.sheet].choose(setOf(key.item), open.parts[key.sheet].orEmpty())
                }
            }
        },
        onOpen = { key, isOpen -> if (key is UuidPath) folded = if (isOpen) folded - key else folded + key },
        ordered = false,
    )
}

private fun SheetPart.row(level: Int) = TreeItem<Any>(key, reference, level, detail = value)

private fun SheetPart.isFoundBy(wanted: String) = reference.contains(wanted, ignoreCase = true) || value.contains(wanted, ignoreCase = true)

/** Each sheet followed by those on it, which keep the order of their pages. */
private fun inTree(places: List<SheetPlace>): List<SheetPlace> {
    val inside = places.groupBy { it.parent?.path }
    fun below(path: UuidPath?): List<SheetPlace> = inside[path].orEmpty().flatMap { listOf(it) + below(it.path) }
    return below(null)
}

@Composable
private fun Nets(names: List<String>) {
    var search by remember { mutableStateOf("") }
    SearchField(search, { search = it }, "Find a net")
    val found = remember(names, search) { names.filter { it.contains(search.trim(), ignoreCase = true) } }
    Tree(items = found.map { TreeItem(it, it.removePrefix("/")) }, chosen = emptySet(), onChoose = {}, ordered = false)
}
