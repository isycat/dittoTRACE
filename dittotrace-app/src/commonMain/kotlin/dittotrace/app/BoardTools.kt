package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.Tool
import dittotrace.board.BoardShape
import dittotrace.board.Dimension
import dittotrace.board.rules.RuleBook
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import dittotrace.painting.Kept
import dittotrace.routing.RouteMode
import dittotrace.routing.RoutingSettings
import dittotrace.snapping.EvenGrid
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes

/** The tools of the board of [document], of which one is in the hand. */
internal class BoardTools(private val document: DesignDocument) : FlatHand {
    /** What is chosen, by the tool that is there when no other is in the hand. */
    val choice = BoardChoice(document)
    val edits = ChoiceEdits(document, choice)
    val several = SeveralEdits(document, choice)
    val areas = AreaEdits(document)
    val shapes = ShapeEdits(document)
    val trackEdits = TrackEdits(document, choice, edits)
    val menus = BoardMenus(document)
    val copying = BoardCopying(document, this)
    val pointing = Pointing(document)

    /** How tracks are routed, for the next one too. */
    var routing: RoutingSettings by mutableStateOf(document.wishes.routing())
        private set

    /** How tracks go that are routed together, the next ones too. */
    var together = Together()
        set(value) {
            field = value
            route?.change(value)
        }

    /** Routes a track, while that is the tool in the hand. */
    var route: RouteTool? by mutableStateOf(null)
        private set

    val jobs = BoardJobs(document, this)

    /** What is done to the board in a panel of its own, or null while nothing is. */
    val job: BoardJob? get() = jobs.now

    /** Measures, while that is the tool in the hand. */
    var measure: MeasureTool? by mutableStateOf(null)
        private set

    /** Puts something new on the board, while that is the tool in the hand. */
    var put: PutTool? by mutableStateOf(null)
        private set

    /** Draws shapes, areas and dimensions, and pulls what is drawn. */
    val sketcher = Sketcher(BoardGround(document))

    /** Whether a panel tells why the two things that are pressed have to be so far apart. */
    var asksGap: Boolean by mutableStateOf(false)

    /** What the held tools of the bar show: how tracks were routed last, and what was put on the board last. */
    private var way: RouteWay by mutableStateOf(RouteWay.SINGLE)
    private var lastPut: Set<PutKind> by mutableStateOf(emptySet())

    /** What is done with the nets that are chosen by their names. */
    val grouping = NetGrouping(
        document,
        document::board,
        { document.openBoard?.nets?.nets.orEmpty().filter { it.connections > 0 }.map { it.name } },
        { document.openBoard?.view?.board?.nets?.let { nets -> choice.nets.mapTo(HashSet(), nets::name) }.orEmpty() },
    ) { choice.refusal = it }

    /** Where the bar of the tools is. */
    val place = document.places.bar("board")

    /** How near the pointer has to come to something, in the units of the board. */
    private val reach: Int get() = document.sight.reach

    val keyActions: List<KeyAction> = sketchKeys(TOOLS, { document.side.showsBoard && isSketching }) { kind ->
        SKETCHED.find { it.sketch == kind }?.let(::take)
    } + listOf(
        action(
            "route",
            "Route a track",
            "Starts a track with the next press, or turns selected drawn lines into construction lines and back",
            KeyCodes.X,
        ) {
            if (!isFree || !shapes.toggleConstruction()) routeFromPointer()
        },
        action("pair", "Pair of tracks", "Routes the two nets of a pair side by side", KeyCodes.X, shift = true) {
            takeRoute(RouteWay.PAIR)
        },
        action("several", "Several at once", "Routes the nets of what is selected together", KeyCodes.X, alt = true) {
            takeRoute(RouteWay.SEVERAL)
        },
        action("via", "Add a via", "Joins the sides of the board, at the end of the track that is routed or where you press", KeyCodes.V) {
            val on = pointing.placeOnTrack
            when {
                route?.sketch != null -> route?.putVia()
                on != null -> putNew(PutTool(PutKind.VIA), listOf(on))
                else -> take(PutKind.VIA)
            }
        },
        action("area", "Copper area", "Fills what you draw around with copper", KeyCodes.Z) { take(PutKind.COPPER) },
        action("measure", "Measure", "Tells how far two places are apart", KeyCodes.M) { takeMeasure() },
        action("finish", "Finish this track", "Keeps the track up to its last corner", KeyCodes.F, {
            canFinish
        }, KeyCodes.ENTER) { finish() },
        action("auto", "Auto trace", "Traces the selected nets by itself", KeyCodes.T) {
            pointing.aim()
            jobs.auto()
        },
        action("auto-all", "Auto trace all nets", "Traces all nets by itself", KeyCodes.T, shift = true) { jobs.auto(isOfChosen = false) },
        action("push", "Push tracks aside", "Moves tracks and vias that are in the way of the one being routed", KeyCodes.P) {
            togglePush()
        },
        action("drop", "Stop", "Drops the track under way, then puts the tool away", KeyCodes.ESCAPE, {
            job?.asks == null && isUnderWay
        }) { stop() },
        action("delete", "Delete", "Takes what is selected off the board", KeyCodes.DELETE, {
            isFree && pointing.hasAim
        }) {
            pointing.aim()
            edits.delete()
            pointing.leave()
        },
        action("drag", "Drag", "Moves what is selected with the pointer until the next press", KeyCodes.D, {
            isFree && pointing.hasAim && document.side == DesignDocument.Side.BOARD
        }) {
            pointing.aim()
            choice.takeInHand()
        },
        edit("turn", "Rotate", "Rotates what is selected by a quarter", KeyCodes.R) { edits.turn() },
        edit("flip", "Flip to the back", "Brings what is selected to the other side of the board", KeyCodes.B) { edits.flip() },
        edit("lock", "Lock", "Keeps what is selected where it is, or lets it go again", KeyCodes.L) { edits.lock(!edits.isLocked) },
        edit("footprint.open", EDIT_PART, "Opens the footprint of the selected part in a tab of its own", KeyCodes.E) {
            document.openChosenFootprint()
        },
        edit("net", "Select the whole net", "Selects all tracks of the net that is selected", KeyCodes.U) { trackEdits.chooseNets() },
        action("nets.group", "Group", GROUPS, KeyCodes.G, ::canGroup, ctrl = true) {
            if (choice.nets.isEmpty()) several.group() else grouping.group()
        },
        action(
            "nets.ungroup",
            "Ungroup",
            UNGROUPS,
            KeyCodes.G,
            ::canGroup,
            shift = true,
            ctrl = true,
        ) { if (choice.nets.isEmpty()) several.ungroup() else grouping.ungroup() },
    ) + copying.keys { id, (title, explains), key, enabled, run -> action(id, title, explains, key, enabled, ctrl = true, run = run) }

    private fun canGroup() = isFree && (choice.nets.isNotEmpty() || choice.items.isNotEmpty())

    /** A part begins on the schematic, and then waits there to be placed. */
    private fun addPart() {
        putAway()
        document.side = DesignDocument.Side.SCHEMATIC
        document.sheetTools.take(SheetKind.PART)
    }

    fun bar(): List<List<Tool>> = listOf(
        listOf(
            Tool("Select", TraceIcons.Select, on = isFree || job?.asks != null) { putAway() },
            Tool(
                "Route a track",
                way.icon,
                keys = listOf(keysOf(way.id)),
                on = route != null,
                family = RouteWay.entries.map { one ->
                    Tool(one.title, one.icon, keys = listOf(keysOf(one.id)), on = route != null && way == one) { takeRoute(one) }
                },
            ) { takeRoute(way) },
            jobs.autoTool,
            held("Add a via", VIAS),
            held("Fill an area with copper", AREAS, teardrops),
            Tool(SheetKind.PART.title, SheetIcons.Part) { addPart() },
            jobs.lengthTool,
            held("Measure", listOf(PutKind.DIMENSION), distance),
            held("Draw", drawings),
            tool(PutKind.TEXT),
        ),
    )

    private val distance
        get() = Tool("Distance", DittoIcons.Straighten, keys = listOf(keysOf("measure")), on = measure != null) { takeMeasure() }

    /** The outline of a board is a rectangle more often than not. */
    private val drawings
        get() = PutKind.DRAWN.sortedBy { it == PutKind.DRAWING && document.sight.layer == Layer.EDGE_CUTS }
    private val teardrops get() = Tool("Teardrops", ToolIcons.Teardrops) { edits.switchTeardrops() }

    private fun tool(kind: PutKind) = Tool(kind.title, kind.icon, keys = keysOf(kind), on = put?.kind == kind) {
        // Its own button puts a tool that draws away again.
        if (put?.kind == kind && kind in PutKind.DRAWN) putAway() else take(kind)
    }

    private fun keysOf(kind: PutKind) = when (kind) {
        PutKind.VIA -> listOf(keysOf("via"))
        PutKind.COPPER -> listOf(keysOf("area"))
        else -> if (kind in SKETCHED) sketchKeyOf(kind.sketch, isSketching) else emptyList()
    }

    /** The tool [name], held for others of its kind. It is the one of [kinds] that was in the hand last, or else its first one. */
    private fun held(name: String, kinds: List<PutKind>, other: Tool? = null): Tool {
        val last = kinds.firstOrNull { it in lastPut }
        val own = kinds.map(::tool)
        val family = when {
            other == null -> own
            other.name == distance.name -> listOf(other) + own
            else -> own + other
        }
        val shown = family.find { it.name == last?.title } ?: family.first()
        return Tool(name, shown.icon, keys = shown.keys, on = family.any { it.on }, family = family, onPick = shown.onPick)
    }

    /** Whether a press chooses things of the board. */
    private val isChoosing: Boolean get() = isFree && !choice.isInHand

    /** Whether something is drawn, or measured to be kept. */
    private val isSketching: Boolean get() = put?.kind in SKETCHED

    /** Whether no tool but Select is in the hand. */
    val isFree: Boolean get() = route == null && measure == null && put == null && !isBusy

    /** Whether a job is open that keeps the board from being worked on. */
    val isBusy: Boolean get() = job?.isInTheWay == true

    /** Takes the tool that puts something new of [kind] on the board. */
    fun take(kind: PutKind) {
        if (kind.sketch == null || sketcher.goesInto != kind.sketch) putAway()
        val family = FAMILIES.find { kind in it }.orEmpty()
        lastPut = lastPut - family.toSet() + kind
        put = PutTool(kind)
        document.openBoard?.let { NewThings(it, document.sight.layer, null).drawnBy(kind) }
            ?.let { (types, layers) -> document.sight.showDrawn(types, layers) }
        sketcher.take(kind.sketch)
    }

    /** The text or barcode that was just put on the board and has yet to be typed. */
    var newText: Uuid? by mutableStateOf(null)

    /** Puts something of the kind that is in the hand between the [corners] around it. */
    fun putArea(corners: List<Point>) {
        put?.let { putNew(it, corners) }
    }

    private fun putNew(tool: PutTool, points: List<Point>) {
        val open = document.openBoard ?: return
        val made = NewThings(open, document.sight.layer, edits.nets.singleOrNull(), routing).put(tool.kind, points)
        made.board?.let { document.keepNew(tool.kind.title, it) }
        newText = document.chosenWords()?.id
        choice.refusal = made.refusal
    }

    /** Whether there is anything to step back from. */
    private val isUnderWay: Boolean
        get() = route != null || measure != null || put != null || choice.items.isNotEmpty() || choice.frame != null ||
            document.problems.chosen != null || asksGap || sketcher.measure.asked != null

    /** One step back: from what is under way, then from the tool, then from what is chosen. */
    private fun stop() {
        val tool = route
        val measuring = measure
        val putting = put
        when {
            sketcher.drop() -> Unit
            measuring != null -> if (!measuring.drop()) measure = null
            putting != null -> putAway()
            tool != null -> if (!tool.drop()) route = null
            choice.putBack() -> Unit
            asksGap && choice.items.isEmpty() -> asksGap = false
            choice.items.isNotEmpty() || choice.nets.isNotEmpty() -> choice.choose(emptySet())
            else -> document.problems.choose(null)
        }
    }

    fun takeRoute(way: RouteWay = this.way) {
        val open = document.openBoard ?: return
        if (route?.way == way) return
        val chosen = open.placed(choice.items)
        putAway()
        this.way = way
        document.sight.showTracks(listOf(document.sight.layer).filter { it.isCopper })
        route = RouteTool(open.rules, way, chosen, choice.nets).also {
            it.change(routing)
            it.change(together)
        }
    }

    /** What is drawn although its type is hidden: what is chosen, and the things that the chosen problem is about. */
    val kept: Kept
        get() = Kept(choice.items + document.problems.chosen?.items.orEmpty().map { it.handle }, choice.nets)

    /** Takes the tool that routes a track, which starts on what is under the pointer where it can. */
    private fun routeFromPointer() {
        val starts = pointing.hasStart
        takeRoute(RouteWay.SINGLE)
        if (starts) press(choice.pointer, Pressing(adds = false, next = false))
        pointing.leave()
    }

    fun finish() {
        route?.let { tool ->
            tool.finish()?.let(::keep)
            letGoOfNets(tool)
        }
        sketcher.finish()
    }

    /** The next tracks that are routed together are for other nets. */
    private fun letGoOfNets(tool: RouteTool) {
        if (tool.way != RouteWay.SEVERAL) return
        tool.chosenNets = emptySet()
        choice.nets = emptySet()
    }

    fun togglePush() = change(routing.withPush(!routing.pushes, otherwise = inTheWay))

    /** What becomes of a track with something in the way that is not pushed aside. */
    private var inTheWay = RouteMode.WALK_AROUND

    fun change(settings: RoutingSettings) {
        if (!settings.pushes) inTheWay = settings.mode
        routing = settings
        route?.change(settings)
    }

    /** What a right press at [at] opens. */
    override fun menu(at: Point): List<MenuEntry> = when {
        choice.isInHand -> toolMenu(::keysOf, true, choice::letGo, choice::putBack)
        !isFree -> toolMenu(::keysOf, canFinish, ::finish, ::putAway)
        choice.pointAt(at, reach) -> menus.onChosen()
        else -> copying.onNothing(::keysOf)
    }

    private val canFinish: Boolean get() = route?.hasFixed == true || sketcher.canFinish

    fun takeMeasure() {
        putAway()
        measure = MeasureTool()
    }

    fun putAway() {
        jobs.drop()
        measure = null
        put = null
        sketcher.take(null)
        route?.drop()
        route = null
    }

    override fun press(at: Point, how: Pressing) {
        val (tool, measuring, putting) = Triple(route, measure, put)
        sketcher.shown.asked = null
        when {
            isBusy -> Unit
            choice.isInHand -> choice.letGo()
            measuring != null -> measuring.press(near(at))
            sketcher.kind != null -> sketcher.press(at)
            putting != null -> putNew(putting, listOf(near(at, document.sight.snaps.evenGrid)))
            tool != null -> route(tool, at)
            how.isDouble && choosesJoined(at) -> Unit
            // A third thing begins a new pair.
            !asksLength(at) -> choice.press(at, reach, how.adds || (asksGap && choice.items.size == 1), how.next, how.isDouble)
        }
    }

    /** Takes the net under a press at [at] for several tracks, or else goes on with the track. */
    private fun route(tool: RouteTool, at: Point) {
        if (choice.nets.isNotEmpty()) tool.chosenNets = choice.nets
        val net = tool.netToAdd(at, reach, document.sight.layer)
        if (net != null) {
            choice.nets += net
            return
        }
        val made = tool.press(at, reach, document.sight.layer)
        tool.sketch?.let {
            if (it.layer != document.sight.layer) document.sight.show(listOf(it.layer), isShown = true)
            document.sight.layer = it.layer
        }
        if (made == null) return
        keep(made)
        letGoOfNets(tool)
    }

    override fun hover(at: Point) {
        measure?.move(near(at))
        put?.move(near(at, document.sight.snaps.evenGrid))
        sketcher.pointer = at
        route?.move(at, reach)
        choice.pointer = at
        if (choice.isInHand) choice.carry(at)
        pointing.move(at, reach)
    }

    override fun leave() = pointing.leave()

    override fun under(at: Point): List<Under> = if (isChoosing && !asksGap) {
        choice.under(document, at, reach)
    } else {
        emptyList()
    }

    override fun lift(at: Point): Boolean {
        pointing.leave()
        if (isFree && !choice.isInHand && !lifts(at)) choice.lift(at, reach)
        return isFree || sketcher.bends(at) || jobs.lift(at)
    }

    /** Begins to pull something drawn at [at] by its end, corner or side, or to move it where it is tied to other things. */
    private fun lifts(at: Point): Boolean {
        val board = document.openBoard?.view?.board ?: return false
        if (document.board?.isLocked == true) return false
        val under = choice.picker.at(at, reach)
        val whole = if (under.any { it in choice.items }) choice.items else under.firstOrNull()?.let(choice.picker::together).orEmpty()
        val shapes = (choice.items + under.take(1)).mapNotNull { board.items.find(it) as? BoardShape }
        if (!sketcher.puller.lift(at, shapes, whole.mapTo(HashSet()) { board.items[it].id })) return false
        val pulled = sketcher.puller.pull
        if (pulled is HandlePull) choice.choose(setOf(board.handles.getValue(pulled.id))) else choice.choose(whole)
        return true
    }

    /** Chooses all lines that are joined to the one at [at]. Whether there are any. */
    private fun choosesJoined(at: Point): Boolean {
        val board = document.openBoard?.view?.board ?: return false
        val shape = choice.picker.at(at, reach).firstOrNull()?.let(board.items::find) as? BoardShape ?: return false
        val all = shape.joined(board.all<BoardShape>())
        if (all.size > 1) choice.choose(all.mapTo(HashSet()) { board.handles.getValue(it) })
        return all.size > 1
    }

    /** Asks for the length of the dimension at [at], where that is the one that is chosen already. */
    private fun asksLength(at: Point): Boolean {
        val one = choice.items.singleOrNull()?.takeIf { it == choice.picker.at(at, reach).firstOrNull() } ?: return false
        return (document.openBoard?.view?.board?.items?.find(one) as? Dimension)?.let { sketcher.measure.ask(it.id) } == true
    }

    private fun near(at: Point, grid: EvenGrid? = null): Point {
        val pixel = document.sight.eye?.run { scale * units } ?: return at
        return document.openBoard?.view?.placeNear(at, pixel, document.sight.snaps, grid) ?: at
    }

    override fun carry(to: Point) {
        if (sketcher.isDragging) {
            sketcher.carry(to)
        } else if (!jobs.carry(to)) {
            choice.carry(to)
        }
    }

    override fun letGo(how: Pressing) {
        if (sketcher.isDragging) {
            sketcher.letGo()
        } else if (!jobs.letGo()) {
            choice.letGo(how.adds)
        }
    }

    private fun keep(rules: RuleBook) {
        document.openBoard?.let { document.change(way.title, it.with(rules)) }
    }

    /** The first key of the action [id], as a menu writes it. */
    fun keysOf(id: String): String = keyActions.first { it.id == "$TOOLS.$id" }.defaults.first().text()

    /** A key for what is chosen, while nothing else is under way. */
    private fun edit(id: String, title: String, explains: String, key: Int, run: () -> Unit) =
        action(id, title, explains, key, { isFree && pointing.hasAim }) {
            pointing.aim()
            run()
        }

    private fun action(
        id: String,
        title: String,
        explains: String,
        key: Int,
        enabled: () -> Boolean = {
            true
        },
        other: Int? = null,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false,
        run: () -> Unit,
    ) = KeyAction(
        id = "$TOOLS.$id",
        title = title,
        explains = explains,
        context = BoardSight.BOARD_KEYS,
        defaults = listOfNotNull(key, other).map { KeyChord(it, control = ctrl, shift = shift, alt = alt) },
        enabled = { document.side.showsBoard && enabled() },
        run = run,
    )

    private companion object {
        /** What has the keys of the tools that draw. */
        val SKETCHED = PutKind.DRAWN + PutKind.DIMENSION
        val VIAS = listOf(PutKind.VIA, PutKind.LASER_VIA, PutKind.VIA_STACK, PutKind.STITCHES)
        val AREAS = listOf(PutKind.COPPER, PutKind.KEEP_OUT)

        /** The kinds that one tool of the bar is held for each, which shows the last one of them. */
        val FAMILIES = listOf(VIAS, AREAS, PutKind.DRAWN)
        const val TOOLS = "dittotrace.board.tools"
    }
}
