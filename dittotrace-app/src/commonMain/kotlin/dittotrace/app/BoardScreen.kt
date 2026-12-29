package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ActionBar
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Fact
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Side
import com.isycat.compose.ditto.StatusLine
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.renderer.OverlayVertices
import dittotrace.board.Barcode
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.Dimension
import dittotrace.board.Footprint
import dittotrace.board.GeneratedTable
import dittotrace.board.Group
import dittotrace.board.Track
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.board.view.BoardView
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.geometry.Polygon
import dittotrace.model.Layer
import dittotrace.painting.FlatEye
import dittotrace.painting.copperLayers
import dittotrace.project.ProjectBoard
import dittotrace.routing.RouteMode
import dittotrace.schematic.Symbol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.key as keyed
import dittotrace.geometry.Box as Extent

/** 16 under the choice between the schematic and the board. */
private val UNDER_THE_SIDES = 62.dp

/** From the window's edge to a bare button beside the panels, more than they are wide. */
private val BESIDE_PANELS = 24.dp

/** How wide the button is that shows the other side, and where it stands when the menus reach over its place. */
private val TURN_OVER = 40.dp
private val BELOW_MENUS = 60.dp

/** What notices leave free for that button in a narrow window. */
private val BESIDE_BUTTON = 48.dp

/** The board of [document] over the whole window, with what floats over it. */
@Composable
internal fun BoardScreen(document: DesignDocument, modifier: Modifier) {
    val board = document.board
    Box(modifier.fillMaxSize().background(VIEW.surface)) {
        if (board == null) {
            ViewEmpty(
                "This design has no board yet",
                Modifier.align(Alignment.Center),
                action = "Start the board",
                onAction = document::startBoard,
            )
            return@Box
        }
        val project = document.project
        ReadBoard(document, board)
        val open = document.openBoard?.takeIf { it.board.file == board.file }
        if (open ==
            null
        ) {
            ViewLoading(Modifier.align(Alignment.Center))
        } else {
            FlatBoard(document.tools.job?.shown ?: open, document, Modifier.fillMaxSize(), document.sight) { document.tools }
        }
        if (open != null) OnTheBoard(document)
        Shade(Modifier.align(Alignment.TopCenter))
        val told = toldIn(document)
        document.tools.choice.carried?.let {
            DragNumber(wayInWords(it), told)
        }
        document.tools.measure?.length?.let {
            DragNumber(millimetres(it), told)
        }
        val panels = open?.let { panelsOf(document, it) }.orEmpty()
        val isBeside = open != null && (document.tools.job != null || document.boardPanels.docked(Edge.Right, panels.map { it.key }))
        OverBoard(document, open?.view, if (isBeside) document.boardPanels.width(Edge.Right) + BESIDE_PANELS else 8.dp)
        // One below the other, as work can go on while something is asked.
        Column(told, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            TouchQuestion(document, Modifier)
            FootprintAsked(document, Modifier)
            WorkTold(document, Modifier)
            document.inStep.Told(Modifier)
        }
        document.toPlace.KeptUp()
        if (open != null) {
            val job = document.tools.job
            PanelArea(
                document.boardPanels,
                panels,
                margins = marginsBeside(document),
                oneOff = job?.let { { it.Panel() } },
            )
            val tools = document.tools
            val isAny = tools.isFree && tools.choice.items.isNotEmpty()
            ActionBar(ActionButtons.beside(tools.bar(), isAny, tools.edits::delete), document.tools.place, Modifier.fillMaxSize())
        }
    }
}

private fun gapPanels(document: DesignDocument, open: OpenBoard): List<PanelSpec> = if (document.tools.asksGap) {
    listOf(PanelSpec(GAP, "Why this gap?", onRename = null, icon = DittoIcons.Help) { GapPanel(open, document) })
} else {
    emptyList()
}

private fun routePanels(document: DesignDocument, open: OpenBoard): List<PanelSpec> {
    val route = document.tools.route ?: return emptyList()
    val sketch = route.sketch ?: return emptyList()
    return listOf(
        PanelSpec(ROUTE, headingOf(sketch, open.view.board), onRename = null, icon = TraceIcons.Route) {
            RoutePanel(route, sketch, document.tools)
        },
    )
}

/** The board as a job would leave it, or else the [open] one. */
private fun DesignDocument.boardShown(open: OpenBoard): Board = (tools.job?.shown ?: open).view.board

/** Where the chosen [part] is, and what the variant that is looked at has other for it. */
private fun placePanel(part: Footprint, document: DesignDocument) = PanelSpec(PLACE, part.title, onRename = null, icon = PartIcons.Part) {
    // Fields of their own for each part: those at the same place would share what undo brings back.
    keyed(part.reference) {
        PlacePanel(part, document.tools)
        document.tools.choice.items.singleOrNull()?.let { PartInVariant(document, it) }
    }
}

/** The panels over a board, but for that of a job. */
private fun panelsOf(document: DesignDocument, open: OpenBoard): List<PanelSpec> {
    val panels = listOf(
        PanelSpec(LAYERS, "Layers", onRename = null) { Layers(document.boardShown(open), document.sight) },
        PanelSpec(BOARD_NETS, "Nets", onRename = null, actions = {
            IconButton(PartIcons.AutoTrace, "Auto trace all of these", { document.tools.jobs.auto(isOfChosen = false) })
        }) { BoardNets(open, document.tools.choice, document.tools.menus::onNets) },
    )
    val route = document.tools.route
    val gap = gapPanels(document, open)
    val part = document.tools.edits.part.takeIf { route == null && gap.isEmpty() && document.tools.job == null }
    val pad = document.tools.choice.chosenPad.takeIf { part != null }
    val one = listOfNotNull(pad).map {
        PanelSpec(PAD, it.name, onRename = null, icon = SymbolIcons.Pad) {
            val scope = rememberCoroutineScope()
            keyed(it.pad.id) { PadPanel(it, open, document.tools.choice) { scope.launch { document.openFootprint(it.part) } } }
        }
    }
    val alone = part.takeIf { pad == null }
    val place = listOfNotNull(alone).map { placePanel(it, document) }
    val words = listOfNotNull(document.chosenWords().takeIf { route == null })
        .map {
            val kind = if (it is Barcode) PutKind.BARCODE else PutKind.TEXT
            PanelSpec(WORDS, kind.title, onRename = null, icon = kind.icon) { keyed(it.id) { WordsPanel(it, document) } }
        }
    val isFree = route == null && gap.isEmpty() && document.tools.job == null
    val clicks = listOfNotNull(document.tools.choice.picker.kinds.panel(document.tools.choice.items.size)).filter {
        isFree &&
            document.drawings.chosen == null
    }
    val toPlace = if (route != null || document.tools.job != null || document.toPlace.waiting.isEmpty()) {
        emptyList()
    } else {
        listOf(PanelSpec(TO_PLACE, "Still to place", onRename = null) { StillToPlace(document.toPlace) })
    }
    val table = tablePanel(document).takeIf { isFree }
    val variant = variantPanel(document).takeIf { isFree && table == null && document.tools.choice.items.isEmpty() }
    return variantPanels(document) + panels.take(1) + drawingPanels(document) + panels.drop(1) + toPlace + clicks +
        problemPanels(document, open) +
        routePanels(document, open) +
        gap +
        one +
        place +
        words +
        (if (isFree && document.drawings.chosen == null) choicePanels(document) else emptyList()) + listOfNotNull(table, variant) +
        document.tools.job?.panels().orEmpty()
}

/** Opens the footprint of [part] in a tab of its own, with the symbol that the sheets have for it. */
private suspend fun DesignDocument.openFootprint(part: Footprint) {
    val symbol = part.origin.path.steps.lastOrNull()
    val placed = project.loadSchematic()?.files?.values.orEmpty().firstNotNullOfOrNull { file ->
        file.items.items.filterIsInstance<Symbol>().find { it.id == symbol }?.let { file.librarySymbol(it)?.asOn(it) }
    }
    PartDocument.openFootprint(this, part.source, placed)
}

/** What is said of several things that are chosen, or of one copper area. */
private fun choicePanels(document: DesignDocument): List<PanelSpec> {
    val choice = document.tools.choice
    val area = document.tools.areas.area?.second
    val several = document.tools.several.parts
    val shape = document.tools.shapes.shape
    return when {
        choice.items.size > 1 -> listOf(
            PanelSpec(
                SEVERAL,
                inWords(document, choice.items),
                onRename = null,
                icon = if (several.isEmpty()) SheetIcons.Group else PartIcons.Part,
            ) { SeveralPanel(document) },
        )
        shape != null -> listOf(
            PanelSpec(
                SHAPE,
                shape.title,
                onRename = null,
                icon = when (shape.figure) {
                    is Figure.Circle -> ToolIcons.Circle
                    is Figure.Rectangle -> ToolIcons.Rectangle
                    else -> ToolIcons.Draw
                },
            ) { keyed(shape.id) { ShapePanel(shape, document) } },
        )
        area != null -> listOf(
            PanelSpec(AREA_ORDER, "On top first", onRename = null) { AreaOrder(document) },
            PanelSpec(AREA, "Copper area", onRename = null, icon = ToolIcons.Area) { keyed(area.id) { AreaPanel(area, document) } },
        )
        else -> emptyList()
    }
}

/** What a drawn thing is called. */
private val BoardShape.title: String
    get() = when (graphic.figure) {
        is Figure.Circle -> "Circle"
        is Figure.Rectangle -> "Rectangle"
        is Figure.Segment -> "Line"
        is Figure.Arc -> "Arc"
        else -> "Drawing"
    }

/** What several things are together, such as "6 capacitors". */
private fun inWords(document: DesignDocument, items: Set<Int>): String =
    document.tools.several.parts.values.takeIf { it.isNotEmpty() }?.let { parts -> PartKind.inWords(parts.map { it.reference }) }
        ?: "${items.size} things"

/** Reads the board when the project has another state than the one in the view, as after an undo, and fills its areas where that is due. */
@Composable
internal fun ReadBoard(document: DesignDocument, board: ProjectBoard) {
    val project = document.project
    LaunchedEffect(project, board, document.filling.asked) {
        val shown = document.openBoard?.takeIf { it.project === project && it.board.file == board.file }
        val read = shown
            ?: document.boardsBefore.of(project, board)
            ?: withContext(Dispatchers.Default) { OpenBoard.of(project, board).readyToSee() }
        if (shown == null) {
            // What was said was of another state.
            document.tools.choice.refusal = null
            document.take(read, project)
        }
        document.filling.run { stop, progress -> fillBeside(read, stop, progress) }?.let { document.take(it, project) }
    }
    val rules = document.openBoard?.rules ?: return
    LaunchedEffect(rules) { document.tools.route?.sync(rules) }
    LaunchedEffect(document.openBoard, document.problems.asked) { document.openBoard?.let { document.problems.checkOn(it) } }
}

/** Where notices stand over the board: below the menus, and in a narrow window between the panels and the button at the right. */
private fun BoxScope.toldIn(document: DesignDocument): Modifier {
    val isTight = document.barRoom.isTight
    val beside = if (isTight) document.boardPanels.besideLeft else 0.dp
    return Modifier.align(Alignment.TopCenter).padding(start = beside, top = UNDER_THE_SIDES, end = if (isTight) BESIDE_BUTTON else 0.dp)
}

/** The bare buttons and the status text over the board. The button at the top stands [end] from the right, clear of the panels there. */
@Composable
private fun BoxScope.OverBoard(document: DesignDocument, view: BoardView?, end: Dp) {
    val sight = document.sight
    val top = if (document.barRoom.covers(end + TURN_OVER)) BELOW_MENUS else 12.dp
    val isFromBack = sight.showing.isFromBack
    IconButton(
        TraceIcons.TurnOver,
        if (isFromBack) "See from the front" else sight.turnOver.title,
        sight::seeOtherSide,
        Modifier.align(Alignment.TopEnd).padding(top = top, end = end),
        size = IconSize.Tool,
        keys = sight.turnOver.defaults.map { it.text() },
        tint = if (isFromBack) VIEW.primary else ON_COPPER,
        tipSide = Side.Left,
        bare = true,
    )
    EyeOnView(Modifier.align(Alignment.BottomEnd).padding(8.dp)) { viewMenu(document) }
    val layers = view?.board?.layers?.copperCount ?: return
    ViewStatus(
        Fact(boardFacts(document, layers).joinToString(" · "), state = Tone.Failed.takeIf { document.problems.errors > 0 }),
        Modifier.align(Alignment.BottomStart),
    )
}

/** Why the last edit or track was refused, or null while there is nothing to say. */
private fun refused(document: DesignDocument): String? = document.tools.run { route?.refusal ?: choice.refusal }

/** Over the panel of what is routed: the net, or how many tracks there are. */
private fun headingOf(sketch: RouteSketch, board: Board) =
    if (sketch.count > 2) "${sketch.count} tracks" else board.nets.name(sketch.net).removePrefix("/").ifEmpty { "Track of no net" }

/** Which net is being routed, or null while none is. */
private fun routing(document: DesignDocument): String? {
    val sketch = document.tools.route?.sketch ?: return null
    if (sketch.count > 2) return "Routing ${sketch.count} nets together"
    val net = document.openBoard?.view?.board?.nets?.name(sketch.net)?.removePrefix("/")?.ifEmpty { "a track of no net" } ?: return null
    val isElsewhere = sketch.wanted != null && document.tools.routing.mode == RouteMode.WALK_AROUND
    return listOfNotNull(
        "Routing $net",
        "${many(sketch.moved, "track")} ${if (sketch.moved == 1) "moves" else "move"} over".takeIf { sketch.moved > 0 },
        "nearest free place".takeIf { isElsewhere },
    ).joinToString(" · ")
}

/** What the status text of a flat board says: what is under way, or else what is looked at, and how large it is shown. */
private fun boardFacts(document: DesignDocument, layers: Int): List<String> {
    val routing = routing(document)
    val carried = document.tools.choice.carrying?.let { carrying ->
        listOfNotNull("Moving ${nameOf(document, carrying.items)}", "on the grid".takeIf { carrying.isOnGrid })
    }
    val nets = document.tools.choice.nets
    fun said(items: Set<Int>) = document.drawings.chosen?.title
        ?: nameOf(document, items).let { if (document.tools.areas.area != null) it else "$it chosen" }
    val chosen = when {
        nets.isNotEmpty() -> "${netsInWords(document, nets)} chosen"
        document.tools.choice.pad != null -> document.tools.choice.chosenPad?.name
        else -> document.tools.choice.items.takeIf { it.isNotEmpty() }?.let(::said)
    }
    val pointed = document.tools.pointing.over?.let { nameOf(document, setOf(it)) }
    val open = document.openBoard
    val job = document.tools.job
    val what = when {
        job != null -> job.status
        routing != null -> listOfNotNull(
            routing,
            open?.missingKnown?.let { "$it lines left to route" }.takeIf { " · " !in routing },
        )
        carried != null -> carried
        document.problems.isChecking -> listOf("Checking the board")
        chosen == null && pointed != null -> listOf("$pointed under the pointer")
        chosen == null && document.problems.all.isNotEmpty() -> listOfNotNull(document.problems.inWords())
        else -> restingFacts(document, layers, chosen)
    }
    return listOfNotNull(refused(document)) + what + listOfNotNull(document.sight.eye?.let { "${it.percent}%" })
}

/** What is said while nothing is under way. */
private fun restingFacts(document: DesignDocument, layers: Int, chosen: String?): List<String> {
    val toPlace = document.toPlace.waiting.size.takeIf { it > 0 }?.let { "${many(it, "part")} to place" }
    return when {
        chosen != null && document.drawings.chosen != null -> listOf(chosen)
        document.sight.layer == Layer.EDGE_CUTS && chosen == null -> listOfNotNull("Board outline", toPlace)
        chosen == null && document.variants.isShown && document.variants.chosen.isNotEmpty() -> variantFacts(document.variants)
        else -> stateOf(document, layers, chosen, toPlace)
    }
}

private fun variantFacts(variants: Variants): List<String> {
    val count = variants.parts().count { it.differs }
    val differences = if (count == 0) "as the full board" else "${many(count, "difference")} from the full board"
    return listOf(variants.chosen, differences)
}

/** What is said of a board on which nothing is under way. */
private fun stateOf(document: DesignDocument, layers: Int, chosen: String?, toPlace: String?): List<String> = listOfNotNull(
    chosen,
    leftOf(document, document.tools.choice.nets),
    document.board?.name,
    layersInWords(document.sight, layers).takeIf { chosen == null && layers > MANY_LAYERS }
        ?: document.inStep.inWords.takeIf { chosen == null }
        ?: "$layers layers",
    toPlace,
    "no problems".takeIf { document.problems.isClean },
)

/** How many connections of the chosen [nets] are still missing, or null where none are or that is not known. */
private fun leftOf(document: DesignDocument, nets: Set<Int>): String? =
    document.openBoard?.missingKnownOf(nets)?.takeIf { it > 0 }?.let { "${many(it, "line")} left to route" }

/** Which layer is worked on, and how many of the copper ones show. */
private fun layersInWords(sight: BoardSight, count: Int): String {
    val shown = copperLayers(count).count { it !in sight.showing.hidden }
    return "${nameOf(sight.layer)} in front \u00b7 $shown of $count layers shown"
}

private fun netsInWords(document: DesignDocument, nets: Set<Int>): String {
    val names = document.openBoard?.view?.board?.nets
    return nets.singleOrNull()?.let { names?.name(it)?.removePrefix("/") } ?: "${nets.size} nets"
}

/** A part by its reference, and else what the one thing is or how many there are. */
internal fun nameOf(document: DesignDocument, items: Set<Int>): String {
    val item = items.singleOrNull()
        ?: return groupName(document)
            ?: if (document.tools.several.parts.size == items.size) many(items.size, "part") else "${items.size} things"
    return when (val it = document.openBoard?.placed(setOf(item))?.singleOrNull()?.item) {
        is Footprint -> it.title
        is Track -> "Track"
        is BoardText -> "Text"
        is Barcode -> "Barcode"
        is BoardShape -> it.title
        is Via -> "Via"
        is GeneratedTable -> it.kind.title
        is Dimension -> "Size"
        is Zone -> if (it.rule == null) "Copper area, ${document.tools.areas.netOf(it)}" else "Area"
        else -> "1 thing"
    }
}

/** What the group is called that all that is chosen makes up, or null where it is none or has no name. */
private fun groupName(document: DesignDocument): String? = document.tools.several.group
    ?.let { document.openBoard?.view?.board?.items?.find(it) as? Group }?.name?.ifEmpty { null }
