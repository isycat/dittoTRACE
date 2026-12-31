package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.Tool
import dittotrace.board.rules.RuleBook
import dittotrace.geometry.Point
import dittotrace.routing.RoutingSettings
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes

/** The tools of the board of [document], of which one is in the hand. */
internal class BoardTools(private val document: DesignDocument) : FlatHand {
    /** What is chosen, by the tool that is there when no other is in the hand. */
    val choice = BoardChoice(document)
    val edits = ChoiceEdits(document, choice)
    val trackEdits = TrackEdits(document, choice, edits)
    val menus = BoardMenus(document)

    /** How tracks are routed, for the next one too. */
    var routing: RoutingSettings by mutableStateOf(RoutingSettings().withPush(true))
        private set

    /** Routes a track, while that is the tool in the hand. */
    var route: RouteTool? by mutableStateOf(null)
        private set

    /** Measures, while that is the tool in the hand. */
    var measure: MeasureTool? by mutableStateOf(null)
        private set

    /** Where the bar of the tools is. */
    val place = BarPlace()

    /** How near the pointer has to come to something, in the units of the board. */
    private val reach: Int get() = reachWith(document.sight)

    fun reachWith(eyes: FlatSight): Int = (REACH * (eyes.eye?.run { scale * units } ?: 0.0)).toInt()

    val keyActions: List<KeyAction> = listOf(
        action("route", "Route a track", "Starts a track with the next press", KeyCodes.X) { takeRoute() },
        action("via", "Add a via", "Changes to the other side of the board while a track is routed", KeyCodes.V, {
            route != null
        }) { route?.putVia() },
        action("measure", "Measure", "Tells how far two places are apart", KeyCodes.M) { takeMeasure() },
        action("finish", "Finish this track", "Keeps the track up to its last corner", KeyCodes.F, {
            route != null
        }, KeyCodes.ENTER) { finish() },
        action("push", "Push tracks aside", "Moves tracks and vias that are in the way of the one being routed", KeyCodes.P) {
            togglePush()
        },
        action("drop", "Stop", "Drops the track under way, then puts the tool away", KeyCodes.ESCAPE, {
            route != null || measure != null || choice.items.isNotEmpty() || choice.frame != null
        }) { stop() },
        action("delete", "Delete", "Takes what is chosen off the board", KeyCodes.DELETE, {
            route == null && choice.items.isNotEmpty()
        }) { edits.delete() },
        edit("turn", "Turn", "Turns what is chosen by a quarter", KeyCodes.R) { edits.turn() },
        edit("flip", "Turn to the back", "Brings what is chosen to the other side of the board", KeyCodes.B) { edits.flip() },
        edit("lock", "Lock", "Keeps what is chosen where it is, or lets it go again", KeyCodes.L) { edits.lock(!edits.isLocked) },
        edit("net", "Choose the whole net", "Chooses all tracks of the net that is chosen", KeyCodes.U) { trackEdits.chooseNets() },
    )

    fun bar(): List<List<Tool>> = listOf(
        listOf(
            Tool("Select", TraceIcons.Select, on = route == null && measure == null) { putAway() },
            Tool("Route a track", TraceIcons.Route, keys = listOf(keysOf("route")), on = route != null) { takeRoute() },
            Tool("Measure", TraceIcons.Measure, keys = listOf(keysOf("measure")), on = measure != null) { takeMeasure() },
        ),
    )

    /** One step back: from what is under way, then from the tool, then from what is chosen. */
    private fun stop() {
        val tool = route
        val measuring = measure
        when {
            measuring != null -> if (!measuring.drop()) measure = null
            tool != null -> if (!tool.drop()) route = null
            !choice.putBack() -> choice.choose(emptySet())
        }
    }

    fun takeRoute() {
        val open = document.openBoard ?: return
        measure = null
        if (route == null) route = RouteTool(open.rules).also { it.change(routing) }
    }

    fun finish() {
        route?.finish()?.let(::keep)
    }

    fun togglePush() = change(routing.withPush(!routing.pushes))

    fun change(settings: RoutingSettings) {
        routing = settings
        route?.change(settings)
    }

    /** What a right press at [at] opens. */
    override fun menu(at: Point): List<MenuEntry> =
        if (route == null && measure == null && choice.pointAt(at, reach)) menus.onChosen() else emptyList()

    fun takeMeasure() {
        putAway()
        measure = MeasureTool()
    }

    fun putAway() {
        measure = null
        route?.drop()
        route = null
    }

    override fun press(at: Point, how: Pressing) {
        measure?.let { return it.press(near(at)) }
        val tool = route ?: return choice.press(at, reach, how.adds, how.next)
        val made = tool.press(at, reach, document.sight.layer)
        tool.sketch?.let { document.sight.layer = it.layer }
        made?.let(::keep)
    }

    override fun hover(at: Point) {
        measure?.move(near(at))
        route?.move(at, reach)
    }

    override fun lift(at: Point): Boolean {
        val isFree = route == null && measure == null
        if (isFree) choice.lift(at, reach)
        return isFree
    }

    private fun near(at: Point): Point {
        val pixel = document.sight.eye?.run { scale * units } ?: return at
        return document.openBoard?.view?.placeNear(at, pixel, document.sight.snaps) ?: at
    }

    override fun carry(to: Point) = choice.carry(to)

    override fun letGo(how: Pressing) = choice.letGo(how.adds)

    private fun keep(rules: RuleBook) {
        document.openBoard?.let { document.change("Route a track", it.with(rules)) }
    }

    /** The first key of the action [id], as a menu writes it. */
    fun keysOf(id: String): String = keyActions.first { it.id == "$TOOLS.$id" }.defaults.first().text()

    /** A key for what is chosen, while nothing else is under way. */
    private fun edit(id: String, title: String, explains: String, key: Int, run: () -> Unit) =
        action(id, title, explains, key, { route == null && measure == null && choice.items.isNotEmpty() }, run = run)

    private fun action(
        id: String,
        title: String,
        explains: String,
        key: Int,
        enabled: () -> Boolean = {
            true
        },
        other: Int? = null,
        run: () -> Unit,
    ) = KeyAction(
        id = "$TOOLS.$id",
        title = title,
        explains = explains,
        context = BoardSight.BOARD_KEYS,
        defaults = listOfNotNull(key, other).map { KeyChord(it) },
        enabled = enabled,
        run = run,
    )

    private companion object {
        const val TOOLS = "dittotrace.board.tools"

        /** How many pixels off a thing the pointer still finds it. */
        const val REACH = 6
    }
}
