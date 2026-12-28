package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.isycat.ditto3d.renderer.OverlayVertices
import dittotrace.geometry.Point
import dittotrace.model.UuidPath
import dittotrace.painting.FlatEye
import dittotrace.schematic.SheetPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

/** The sheet at [place], seen by [eyes]. The part that is chosen on it is lit on the board. */
@Composable
internal fun BoxScope.ShownSheet(open: OpenSchematic, place: SheetPlace, document: DesignDocument, eyes: FlatSight) {
    // The sheet as it was stays until it is read again after an edit.
    val sheet by produceState<OpenSheet?>(null, open, place.path) {
        value = withContext(Dispatchers.Default) { open.sheet(place.path)?.also { it.painting.triangles() } }
    }
    val sight = document.sheets[place.path]
    val shown = sheet?.takeIf { it.view.path == place.path }
    if (shown == null) {
        LoadingMark(Modifier.align(Alignment.Center))
    } else {
        FlatSheet(shown, sight, open.parts[place.path].orEmpty(), eyes)
    }
    val part = remember(open, sight.part) { sight.part?.let(open::part) }
    LaunchedEffect(part) { document.sheets.lit = part }
}

@Composable
private fun BoxScope.Schematic(open: OpenSchematic, document: DesignDocument) {
    val places = open.schematic.hierarchy.places
    val place = open.placeShown(document.sheets) ?: return
    val sight = document.sheets[place.path]
    ShownSheet(open, place, document, sight)
    val part = remember(open, sight.part) { sight.part?.let(open::part) }
    StatusLine(
        listOf(
            Fact(
                listOfNotNull(
                    sight.chosenPart?.let {
                        "$it chosen"
                    },
                    "${place.name}, page ${place.number} of ${places.size}",
                ).joinToString(" · "),
            ),
        ),
        emptyList(),
        Modifier.align(Alignment.BottomStart),
        onView = true,
    )
    PanelArea(
        document.sheetPanels,
        listOf(
            PanelSpec(SHEETS, "Sheets", onRename = null) { Sheets(open, document.sheets, place) },
            PanelSpec(NETS, "Nets", onRename = null) { Nets(open.netNames) },
        ) + listOfNotNull(part).map { PanelSpec(PART, it.reference, onRename = null) { PartPanel(it, document) } },
    )
}

/** A sheet seen straight on. A press chooses what is under the pointer, or nothing. */
@Composable
private fun FlatSheet(sheet: OpenSheet, sight: SheetSight, parts: List<SheetPart>, eyes: FlatSight) {
    val triangles = remember(sheet, sight.chosen) { OverlayVertices(sheet.painting.triangles(sight.chosen), version = nextVersion()) }
    FlatView(
        FlatPicture(sheet.painting, triangles),
        eyes,
        Modifier.fillMaxSize(),
        hand = object : FlatHand {
            override fun press(at: Point, how: Pressing) = sight.choose(sheet.at(at, eyes.eye?.scale ?: 0.0), parts)
        },
    ) { width, height -> FlatEye.around(sheet.painting.box, width, height, units = FlatEye.SHEET_UNITS) }
}

/** The smallest thing at [point], as a wire in front of the sheet symbol around it. */
private fun OpenSheet.at(point: Point, scale: Double): Int? =
    view.hits(point, (REACH * scale * FlatEye.SHEET_UNITS).toInt()).minByOrNull { item ->
        view.box(item).run { width.toLong() * height }
    }

/** How many pixels off a thing a press still chooses it. */
private const val REACH = 4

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
                    sights[key.sheet].choose(key.item, open.parts[key.sheet].orEmpty())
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
