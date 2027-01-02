package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ActionBar
import com.isycat.compose.ditto.BesidePanels
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Prompt
import com.isycat.compose.ditto.Side
import com.isycat.compose.ditto.Tone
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
import dittotrace.model.Layer
import dittotrace.painting.copperLayers
import dittotrace.project.ProjectBoard
import dittotrace.routing.RouteMode
import kotlinx.coroutines.withContext
import androidx.compose.runtime.key as keyed

/** 16 under the choice between the schematic and the board. */
private val UNDER_THE_SIDES = 62.dp

/** From the window's edge to a bare button beside the panels, more than they are wide. */
private val BESIDE_PANELS = 24.dp

/** How wide the button is that shows the other side, and where it stands when the menus reach over its place. */
private val TURN_OVER = 40.dp
internal val BELOW_MENUS = 60.dp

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
            FlatBoard(document.boardShown(open), document, Modifier.fillMaxSize(), document.sight) { document.tools }
        }
        if (open != null) OnTheBoard(document)
        Shade(Modifier.align(Alignment.TopCenter))
        val told = toldIn()
        document.tools.choice.carried?.let {
            DragNumber(wayInWords(it), told)
        }
        document.tools.measure?.length?.let {
            DragNumber(millimetres(it), told)
        }
        val panels = open?.let { panelsOf(document, it) }.orEmpty()
        val isBeside = open != null &&
            (
                (document.tools.job != null && document.tools.job?.asks == null) ||
                    document.boardPanels.docked(Edge.Right, panels.map { it.key })
                )
        OverBoard(document, open?.view, if (isBeside) document.boardPanels.width(Edge.Right) + BESIDE_PANELS else 8.dp)
        document.toPlace.KeptUp()
        if (open != null) {
            val job = document.tools.job
            PanelArea(
                document.boardPanels,
                panels,
                margins = marginsBeside(document),
                modifier = Modifier.answersFirst(document),
                oneOff = job?.takeIf { it.asks == null }?.let { { it.Panel() } },
            )
            val tools = document.tools
            val isAny = tools.isFree && tools.choice.items.isNotEmpty()
            ActionBar(ActionButtons.beside(tools.bar(), isAny, tools.edits::delete), document.tools.place, Modifier.fillMaxSize())
        }
        NoProblems(document.problems, Modifier.align(Alignment.BottomCenter).padding(bottom = TOOLS_HIGH))
        Asked(document, told)
    }
}

/**
 * What is asked and told over the panels, where a narrow window has no room beside them. One question at a time, in the order in which they
 * came up; that of a sketch stands in the view itself. What is told waits until nothing is asked.
 */
@Composable
private fun Asked(document: DesignDocument, modifier: Modifier) =
    Column(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        val asks = document.tools.job?.asks
        when (document.questions.now) {
            is NetTouch -> TouchQuestion(document, Modifier)
            QuestionQueue.Footprints -> FootprintAsked(document, Modifier)
            is LeftoverQuestions.Waiting -> LeftoverQuestion(document, Modifier)
            else -> if (asks != null) {
                Prompt(asks.text, asks.answers, about = asks.about, icon = asks.icon)
            } else {
                WorkTold(document, Modifier)
                document.inStep.Told(Modifier)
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
            RoutePanel(route, sketch, document, document.equal.spanFor(sketch, open))
        },
    )
}

/** The board as a job would leave it, or else the [open] one. */
private fun DesignDocument.boardShown(open: OpenBoard): OpenBoard = tools.job?.shown ?: open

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
    val lengths = equalPanels(document)
    val hidden = if (lengths.isEmpty() && document.tools.job !is EqualJob) emptySet() else setOf(PROBLEM, VARIANT)
    return boardPanels(document, open, listPanels(document, open)).filter { it.key !in hidden } + lengths + TraceProgram.git.panel(document)
}

private fun listPanels(document: DesignDocument, open: OpenBoard) = listOf(
    PanelSpec(LAYERS, "Layers", onRename = null) { Layers(document.boardShown(open).view.board, document.sight) },
    PanelSpec(BOARD_NETS, "Nets", onRename = null, actions = {
        IconButton(PartIcons.AutoTrace, "Auto trace all of these", { document.tools.jobs.auto(isOfChosen = false) })
    }) {
        BoardNets(
            document,
            document.boardShown(open),
            (document.tools.job as? AutoJob)?.left,
            document.tools.menus::onNets,
        )
    },
)

private fun boardPanels(document: DesignDocument, open: OpenBoard, panels: List<PanelSpec>): List<PanelSpec> {
    val route = document.tools.route
    val gap = gapPanels(document, open)
    val part = document.tools.edits.part.takeIf { route == null && gap.isEmpty() && !document.tools.isBusy }
    val pad = document.tools.choice.chosenPad.takeIf { part != null }
    val one = listOfNotNull(pad).map {
        PanelSpec(PAD, it.name, onRename = null, icon = SymbolIcons.Pad) {
            keyed(it.pad.id) { PadPanel(it, open, document.tools.choice) { document.footprintWanted = it.part } }
        }
    }
    val alone = part.takeIf { pad == null }
    val place = listOfNotNull(alone).map { placePanel(it, document) }
    val words = listOfNotNull(document.chosenWords().takeIf { route == null })
        .map {
            val kind = if (it is Barcode) PutKind.BARCODE else PutKind.TEXT
            PanelSpec(WORDS, kind.title, onRename = null, icon = kind.icon) { keyed(it.id) { WordsPanel(it, document) } }
        }
    val isFree = route == null && gap.isEmpty() && !document.tools.isBusy
    val clicks = listOfNotNull(document.tools.choice.picker.kinds.panel(document.tools.choice.items.size)).filter {
        isFree &&
            document.drawings.chosen == null
    }
    val toPlace = if (route != null || document.tools.isBusy || document.toPlace.waiting.isEmpty()) {
        emptyList()
    } else {
        listOf(PanelSpec(TO_PLACE, "Still to place", onRename = null) { StillToPlace(document.toPlace) })
    }
    val table = tablePanel(document).takeIf { isFree }
    val ofJob = document.tools.job?.panels().orEmpty()
    val variant = variantPanel(document).takeIf { isFree && table == null && document.tools.choice.items.isEmpty() }
    return variantPanels(document) + panels.take(1) + drawingPanels(document) + panels.drop(1) + toPlace + clicks +
        problemPanels(document, open).filter { problem -> ofJob.none { it.key == problem.key } } +
        routePanels(document, open) +
        gap +
        one +
        place +
        words +
        (if (isFree && document.drawings.chosen == null) choicePanels(document) else emptyList()) + listOfNotNull(table, variant) +
        ofJob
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
                shape.graphic.figure.title,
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
            ?: withContext(Background) { OpenBoard.of(project, board).readyToSee() }
        if (shown == null) {
            // What was said was of another state.
            document.tools.choice.refusal = null
            document.take(read, project)
        }
        document.filling.run { stop, progress -> fillBeside(read, stop, progress) }?.let { document.take(it, project) }
    }
    LaunchedEffect(document.openBoard) { document.openBoard?.let { document.equal.read(it) } }
    val rules = document.openBoard?.rules ?: return
    LaunchedEffect(rules) { document.tools.route?.sync(rules) }
    LaunchedEffect(document.openBoard, document.problems.asked) { document.openBoard?.let { document.problems.checkOn(it) } }
}

/** Where notices stand over the board: in the middle of the window, below the menus. */
@Composable
private fun BoxScope.toldIn(): Modifier = Modifier.align(Alignment.TopCenter).padding(top = UNDER_THE_SIDES).underNotices()

/** The bare buttons and the status text over the board. The one at the top stands beside the panels, which reach [end] from the right. */
@Composable
private fun BoxScope.OverBoard(document: DesignDocument, view: BoardView?, end: Dp) {
    val sight = document.sight
    val top = if (document.barRoom.covers(end + TURN_OVER)) BELOW_MENUS else 12.dp
    val isFromBack = sight.showing.isFromBack
    BesidePanels(document.boardPanels, Edge.Right, low = false, margins = PaddingValues(top = top, end = 8.dp)) {
        IconButton(
            TraceIcons.TurnOver,
            if (isFromBack) "See from the front" else sight.turnOver.title,
            sight::seeOtherSide,
            size = IconSize.Tool,
            keys = sight.turnOver.defaults.map { it.text() },
            tint = if (isFromBack) VIEW.primary else ON_COPPER,
            tipSide = Side.Left,
            bare = true,
        )
    }
    EyeBeside(document.boardPanels) { listOf(document.frameKey.item(), MenuLine) + viewMenu(document) }
    val layers = view?.board?.layers?.copperCount ?: return
    ViewStatus(
        boardFacts(document, layers).joinToString(" · "),
        Modifier.align(Alignment.BottomStart),
        toneOf(document),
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
        ?: nameOf(document, items).let { if (document.tools.areas.area != null) it else "$it selected" }
    val chosen = when {
        nets.isNotEmpty() -> "${netsInWords(document, nets)} selected"
        document.tools.choice.pad != null -> document.tools.choice.chosenPad?.name
        else -> document.tools.choice.items.takeIf { it.isNotEmpty() }?.let(::said)
    }
    val pointed = document.tools.pointing.over?.let { nameOf(document, setOf(it)) }
    val open = document.openBoard
    val equal = equalInWords(document)
    val job = document.tools.job
    val what = when {
        job != null -> job.status
        routing != null -> listOfNotNull(
            routing,
            open?.missingKnown?.let { "${many(it, "line")} left to route" }.takeIf { " · " !in routing },
        )
        carried != null -> carried
        equal != null -> listOf(equal)
        document.problems.isChecking -> listOf("Checking the board")
        chosen == null && pointed != null -> listOf("$pointed under the pointer")
        chosen == null && document.leftovers.all.isNotEmpty() ->
            listOf(many(document.leftovers.all.size + document.problems.all.size, "problem"))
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

/** The nets that are chosen and how many of their group are as long as they are to be, or null where they aren't to be equal. */
private fun equalInWords(document: DesignDocument): String? {
    val equal = document.equal.shown?.let { document.equal.of(it.name) } ?: return null
    val nets = document.tools.choice.nets
    return "${if (nets.size < equal.nets.size) netsInWords(document, nets) else equal.group} \u00b7 ${equal.countInWords}"
}

/** The colour of the dot before what is said: whether the nets that are looked at are equal, or else the worst that is known of the board. */
internal fun toneOf(document: DesignDocument): Tone {
    val equal = (document.tools.job as? EqualJob)?.after ?: document.equal.shown?.let { document.equal.of(it.name) }
    return when {
        equal != null -> if (equal.areEqual) Tone.Good else Tone.Warning
        document.problems.errors > 0 -> Tone.Failed
        document.problems.all.isNotEmpty() || document.leftovers.all.isNotEmpty() || refused(document) != null -> Tone.Warning
        else -> Tone.Good
    }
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
        is BoardShape -> it.graphic.figure.title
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
