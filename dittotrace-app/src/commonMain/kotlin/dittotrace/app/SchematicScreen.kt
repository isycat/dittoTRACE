package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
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
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelEye
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.TreeItem
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import dittotrace.painting.Kept
import dittotrace.schematic.SheetPlace
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.key as keyed
import dittotrace.geometry.Box as Extent

/** What is still being worked out ([isDone] false), or came to [value]. */
internal class Worked<T>(val isDone: Boolean, val value: T?)

/** The schematic of [document], once it is read. */
@Composable
internal fun openSchematic(document: DesignDocument): Worked<OpenSchematic> {
    val project = document.project
    val opened by produceState(Worked<OpenSchematic>(false, null), project) {
        // An edit of the board leaves the sheets as they are, so they are neither read nor drawn again.
        val before = value.value
        val now = withContext(Background) { OpenSchematic.of(project, before) }
        if (now == null || now !== before) value = Worked(true, now)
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
    Box(modifier.fillMaxSize().background(VIEW.surface)) {
        val open = opened.value
        when {
            open != null -> Schematic(open, document)
            opened.isDone -> ViewEmpty("This design has no schematic yet", Modifier.align(Alignment.Center))
            else -> ViewLoading(Modifier.align(Alignment.Center))
        }
    }
}

/** The sheet at [place], seen by [eyes], under the hand of the tools where it [takesTools]. The part that is chosen on it is lit on the board. */
@Composable
internal fun BoxScope.ShownSheet(open: OpenSchematic, place: SheetPlace, document: DesignDocument, eyes: FlatSight, takesTools: Boolean) {
    val sheets = document.sheets
    // The sheet as it was stays until it is read again after an edit.
    LaunchedEffect(open, place.path) {
        val read = withContext(Background) { open.sheet(place.path)?.also { it.painting.triangles() } }
        sheets.nets = open
        sheets.read = read
        if (document.sheetTools.choice.carried == null) sheets.follow(document.project.loadSchematic())
    }
    LaunchedEffect(document.project) { sheets.follow(document.project.loadSchematic()) }
    val shown = sheets.shown?.takeIf { it.view.path == place.path }
    if (shown == null) {
        ViewLoading(Modifier.align(Alignment.Center))
    } else {
        FlatSheet(shown, document, eyes, takesTools)
    }
    val sight = sheets[place.path]
    val part = remember(open, sight.part) { sight.part?.let(open::part) }
    LaunchedEffect(part) { sheets.lit = part }
}

/** What the status text says: what is under way, or else what is chosen and [where] that is, and how large it is shown. */
private fun sheetFacts(document: DesignDocument, sight: SheetSight, where: String): List<String> {
    val tools = document.sheetTools
    val chosen = tools.adder.symbol?.name?.takeIf { tools.pen?.kind == SheetKind.PART } ?: chosenInWords(document, sight)
    val replacing = tools.replace.status?.takeIf { tools.replace.isOpen }
    val job = document.tools.job?.takeIf { it.isOfDesign }?.status
    return (replacing?.let(::listOf) ?: job ?: (listOfNotNull(tools.choice.refusal, chosen) + where)) +
        listOfNotNull(sight.eye?.let { "${it.percent}%" })
}

/** What the heading of the list of sheets offers: a new sheet, and how the list is shown. */
@Composable
private fun SheetsActions(document: DesignDocument) {
    IconButton(DittoIcons.Add, "Add a sheet", { document.sheetTools.take(SheetKind.SHEET) }, size = IconSize.Small, bare = true)
    PanelEye {
        with(document.wishes) { listOf(MenuItem("Group by type", checked = groupsByType) { groupsByType = !groupsByType }) }
    }
}

@Composable
private fun BoxScope.Schematic(open: OpenSchematic, document: DesignDocument) {
    val places = open.schematic.hierarchy.places
    val place = open.placeShown(document.sheets) ?: return
    val sight = document.sheets[place.path]
    val tools = document.sheetTools
    ShownSheet(open, place, document, sight, takesTools = true)
    EyeBeside(document.sheetPanels) { listOf(document.frameKey.item(), MenuLine) + sheetViewMenu(document) }
    val waiting = document.leftovers.all.size
    val boards = if (document.project.head.boards.size > 1) "boards" else "board"
    val facts = listOfNotNull("${many(waiting, "problem")} on the $boards".takeIf { waiting > 0 }) +
        sheetFacts(document, sight, "${place.name}, page ${place.number} of ${places.size}")
    val problems = document.sheetProblems
    LookForProblems(open, problems, document.project.head.accepted, document.shelf.known)
    val problem = problems.chosen?.takeIf { problems.isOn && it.sheet == place.path }
    sight.eye?.let { eye -> if (problem != null) ProblemMark(open, problem, eye) }
    val (words, state) = withProblems(problems, facts.joinToString(" \u00b7 "))
    ViewStatus(words, Modifier.align(Alignment.BottomStart), state)
    JoinQuestion(document, Modifier.align(Alignment.TopCenter).padding(top = BELOW_BAR).underNotices())
    LeftoversAsked(document, Modifier.align(Alignment.TopCenter).padding(top = BELOW_BAR).underNotices())
    val scope = rememberCoroutineScope()
    val part = remember(open, sight.part) { sight.part?.let(open::part) }
    val panels = listOf(
        PanelSpec(SHEETS, "Sheets", onRename = null, actions = { SheetsActions(document) }) {
            Sheets(document, open, place) { rows ->
                val paths = rows.flatMapTo(HashSet()) { open.part(it)?.onBoard.orEmpty() }
                document.sight.pointed = Kept(document.openBoard?.footprintsOf(paths).orEmpty())
            }
        },
        PanelSpec(NETS, "Nets", onRename = null) { Nets(open, document) },
    ) + listOfNotNull(problemList(open, problems, document) { scope.launch { problems.look(open) } })
    val right = chosenPanel(open, part, document)
    val adds = tools.pen?.kind == SheetKind.PART
    val job = document.tools.job?.takeIf { it.isOfDesign }
    PanelArea(
        document.sheetPanels,
        panels + TraceProgram.git.panel(document) +
            listOfNotNull(
                problem?.let {
                    problemPanel(open, problems, it)
                },
                right,
            ).filter { !adds && !tools.replace.isOpen && job == null },
        margins = marginsBeside(document),
        oneOff = when {
            adds -> ({ AddPartPanel(document) })
            tools.replace.isOpen -> ({ ReplacePanel(document) })
            job != null -> ({ job.Panel() })
            else -> null
        },
    )
    ActionBar(
        ActionButtons.beside(tools.bar(), tools.pen == null && tools.choice.items.isNotEmpty(), tools.edits::delete),
        tools.place,
        Modifier.fillMaxSize(),
    )
}

/** What is asked about the board, which the small view shows as long as that is asked. */
@Composable
private fun LeftoversAsked(document: DesignDocument, modifier: Modifier) {
    val small = document.small
    val first = document.leftovers.asked.firstOrNull()
    if (first != null) {
        DisposableEffect(document) {
            val before = small.isOpen to small.place.tab
            val board = document.board
            small.place.tab = DesignDocument.Side.BOARD.ordinal
            small.isOpen = true
            onDispose {
                small.isOpen = before.first
                small.place.tab = before.second
                document.project.head.boards.find { it.file == board?.file }?.let { document.show(it, onlySeen = true) }
            }
        }
        LaunchedEffect(first.key, document.openBoard?.board?.file) { document.leftovers.placeOf(first)?.let(small.board::lookAt) }
    }
    LeftoverQuestion(document, modifier)
}

/** The panel of what is chosen, of which [part] is the only one where it is a part. */
@Composable
private fun chosenPanel(open: OpenSchematic, part: ChosenPart?, document: DesignDocument): PanelSpec? {
    val tools = document.sheetTools
    val chosen = tools.choice.items
    val several = remember(open, chosen) { tools.choice.partsOf(open) }
    return when {
        tools.pen?.kind == SheetKind.POWER -> PanelSpec(POWER, SheetKind.POWER.title, onRename = null, icon = SheetIcons.Power) {
            PowerPanel(tools)
        }
        part != null -> PanelSpec(PART, part.reference, {
            tools.rows.name(part.key, it)
        }, icon = SheetIcons.Part, actions = { DatasheetButton(part) }) {
            // Fields of their own for each choice: parts with the same text would share what undo brings back.
            keyed(part.key) { PartPanel(part, document) }
        }
        several.size > 1 -> PanelSpec(SEVERAL, many(several.size, "part"), onRename = null, icon = SheetIcons.Part) {
            keyed(chosen) { SeveralOnSheet(several, document) }
        }
        tools.names.words != null -> PanelSpec(SHEET_WORDS, tools.names.heading, onRename = null, icon = tools.names.icon) {
            keyed(tools.names.chosen?.id) { SheetWords(tools, document) }
        }
        else -> null
    }
}

/** What is chosen: a part by its name, which the board shows too, and else how many things there are. */
private fun chosenInWords(document: DesignDocument, sight: SheetSight): String? {
    val part = sight.chosenPart
    return when {
        part != null -> if (document.board == null) "$part selected" else "$part selected, lit on the board too"
        sight.chosen.isEmpty() -> null
        sight.chosen.size == 1 -> "${document.sheetTools.names.said} selected"
        // A group is chosen along with what is in it, and is no thing of its own.
        else -> "${many(sight.chosen.size - document.sheetTools.order.groups.size, "thing")} selected"
    }
}

/** A sheet seen straight on, with what is being drawn on it. */
@Composable
private fun BoxScope.FlatSheet(sheet: OpenSheet, document: DesignDocument, eyes: FlatSight, takesTools: Boolean) {
    val sight = document.sheets[sheet.view.path]
    val showing = document.sheets.showing
    val triangles = remember(sheet, sight.chosen, showing) {
        sheet.painting.triangles(sight.chosen, showing)
    }
    val accent = VIEW.primary
    val fault = VIEW.error
    val tools = document.sheetTools
    FlatView(
        FlatPicture(sheet.painting, triangles),
        eyes,
        Modifier.fillMaxSize(),
        hand = if (takesTools) tools else remember(document) { SmallSheetHand(document, eyes) },
        over = { eye ->
            tools.pen?.let { drawWay(it, eye, accent) }
            document.sheetProblems.chosen?.takeIf {
                document.sheetProblems.isOn && it.sheet == sheet.view.path
            }?.let { drawRing(at(it.at, eye), fault) }
            tools.replace.marksOn(sheet.view.path).forEach { (box, isLit) -> drawFound(box, isLit, eye, accent) }
            tools.adder.outline?.let { drawOutline(it, eye, accent) }
            if (takesTools) drawSwap(tools.choice.swap, eye, accent)
            tools.choice.frame?.let { (from, to) -> drawFrame(at(from, eye), at(to, eye), accent) }
        },
        grid = Grid(PITCH, document.wishes.gridOpacity),
        corner = document.small.corner(document),
        hasBackground = document.wishes.hasBackground,
    ) { width, height ->
        val eye = FlatEye.around(sheet.area, width, height, units = FlatEye.SHEET_UNITS)
        // One begins on an empty sheet at its true size.
        if (takesTools && sheet.view.file.items.handles.asList().isEmpty()) eye.copy(scale = FlatEye.TRUE_SIZE / PERCENT) else eye
    }
    if (takesTools) SwapLabel(tools.choice, eyes)
}

private const val PERCENT = 100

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

/** Marks a text that was found, more strongly where its row [isLit]. */
private fun DrawScope.drawFound(box: Extent, isLit: Boolean, eye: FlatEye, accent: Color) {
    val room = 3.dp.toPx()
    val (from, to) = at(box.origin, eye) to at(box.end, eye)
    val corner = CornerRadius(4.dp.toPx())
    val start = from - Offset(room, room)
    val size = Size(to.x - from.x + 2 * room, to.y - from.y + 2 * room)
    drawRoundRect(accent.copy(alpha = if (isLit) LIT else FOUND), start, size, corner)
    drawRoundRect(accent, start, size, corner, style = Stroke((if (isLit) 2.dp else 1.dp).toPx()))
}

private const val FOUND = 0.16f
private const val LIT = 0.32f

/** Draws a dashed line around [box], as around the part that hangs on the pointer. */
internal fun DrawScope.drawOutline(box: Extent, eye: FlatEye, accent: Color) {
    val room = 6.dp.toPx()
    val (from, to) = at(box.origin, eye) to at(box.end, eye)
    val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    val size = Size(to.x - from.x + 2 * room, to.y - from.y + 2 * room)
    drawRect(accent, from - Offset(room, room), size, style = Stroke(1.dp.toPx(), pathEffect = dashes))
}

/** Draws the corners that were pressed for something new, on to the pointer. */
private fun DrawScope.drawWay(pen: SheetPen, eye: FlatEye, accent: Color) {
    val places = pen.way.map { at(it, eye) }
    when {
        pen.kind.shape != PenShape.BOX || places.size < 2 -> drawPoints(places, PointMode.Polygon, accent, 2.dp.toPx(), StrokeCap.Round)
        pen.kind == SheetKind.CIRCLE ->
            drawCircle(accent, (places.last() - places.first()).getDistance(), places.first(), style = Stroke(2.dp.toPx()))
        else -> drawFrame(places.first(), places.last(), accent)
    }
    places.lastOrNull()?.let { drawCircle(accent, 4.dp.toPx(), it) }
}

/** The nets of the schematic. Lines that are chosen on the sheet light theirs. */
@Composable
private fun Nets(open: OpenSchematic, document: DesignDocument) {
    val sights = document.sheets
    var search by remember { mutableStateOf("") }
    var unfolded by remember { mutableStateOf(emptySet<NetRow>()) }
    SearchField(search, { search = it }, "Find a net")
    val groups = remember(open, document.project) {
        NetGroups.of(RulesEdits(document, null).classes, open.netNames).filter { !it.group.isDefault }
    }
    val rows = remember(open, groups, search, unfolded) { netRows(open.netNames, search.trim(), unfolded, groups) }
    val path = sights.shown?.view?.path
    val sight = path?.let { sights[it] }
    val items = sight?.chosen.orEmpty()
    val byName = sight?.nets.orEmpty()
    val chosen = remember(open, path, items, byName) {
        val symbols = path?.let { open.parts[it] }.orEmpty().mapTo(HashSet()) { it.key.item }
        when {
            path == null || byName.isNotEmpty() -> byName
            else -> items.filter { it !in symbols }.flatMapTo(HashSet()) { open.netsOf(path, it) }
        }
    }
    val picks = NetPicks(chosen, byName, { row -> if (row is NetRow.OfRules) groups.netsOf(row) else setOf((row as NetRow.One).name) }) {
        sights.chooseNets(open, it)
    }
    NetTree(
        rows,
        picks,
        { row, isOpen -> unfolded = if (isOpen) unfolded + row else unfolded - row },
        document.sheetTools.grouping,
        document.sheetTools::onNets,
    ) { names ->
        val nets = document.openBoard?.view?.board?.nets
        document.sight.pointed = Kept(nets = names.mapNotNullTo(HashSet()) { nets?.find(it) })
    }
}

/** The rows for the nets with these [names]: first the [groups] of the rules, then the nets in none of them, with [search] in their names. */
internal fun netRows(names: List<String>, search: String, unfolded: Set<NetRow>, groups: List<NetGroup>): List<TreeItem<NetRow>> {
    fun row(name: String, level: Int) = TreeItem<NetRow>(NetRow.One(name), name.removePrefix("/"), level)
    val grouped = groups.flatMapTo(HashSet()) { it.nets }
    return groupRows(names, { it }, NetsSought(groups, search, unfolded), { many(it.size, "net") }, ::row) +
        names.filter { it !in grouped && it.contains(search, ignoreCase = true) }.map { row(it, 0) }
}

/** Keeps the status text clear of the panels. */
internal val BELOW_PANELS = 44.dp

/** Keeps a question clear of the menus. */
private val BELOW_BAR = 72.dp
