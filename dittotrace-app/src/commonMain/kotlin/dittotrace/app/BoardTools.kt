package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.Tool
import dittotrace.board.rules.RuleBook
import dittotrace.geometry.Point
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes

/** The tools of the board of [document], of which one is in the hand. */
internal class BoardTools(private val document: DesignDocument) : FlatHand {
    /** What is chosen, by the tool that is there when no other is in the hand. */
    val choice = BoardChoice(document)

    /** Routes a track, while that is the tool in the hand. */
    var route: RouteTool? by mutableStateOf(null)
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
        action("finish", "Finish this track", "Keeps the track up to its last corner", KeyCodes.F, {
            route != null
        }, KeyCodes.ENTER) { route?.finish()?.let(::keep) },
        action("push", "Push tracks aside", "Moves tracks and vias that are in the way of the one being routed", KeyCodes.P, {
            route != null
        }) { route?.run { change(settings.withPush(!settings.pushes)) } },
        action("drop", "Stop", "Drops the track under way, then puts the tool away", KeyCodes.ESCAPE, {
            route != null || choice.items.isNotEmpty() || choice.frame != null
        }) { stop() },
        action("delete", "Delete", "Takes what is chosen off the board", KeyCodes.DELETE, {
            route == null && choice.items.isNotEmpty()
        }) { choice.delete() },
    )

    fun bar(): List<List<Tool>> = listOf(
        listOf(
            Tool("Select", TraceIcons.Select, on = route == null) { putAway() },
            Tool("Route a track", TraceIcons.Route, keys = keysOf("route"), on = route != null) { takeRoute() },
        ),
    )

    /** One step back: from what is under way, then from the tool, then from what is chosen. */
    private fun stop() {
        val tool = route
        when {
            tool != null -> if (!tool.drop()) route = null
            !choice.putBack() -> choice.clear()
        }
    }

    fun takeRoute() {
        val open = document.openBoard ?: return
        if (route == null) route = RouteTool(open.rules)
    }

    fun putAway() {
        route?.drop()
        route = null
    }

    override fun press(at: Point, how: Pressing) {
        val tool = route ?: return choice.press(at, reach, how.adds, how.next)
        val made = tool.press(at, reach, document.sight.layer)
        tool.sketch?.let { document.sight.layer = it.layer }
        made?.let(::keep)
    }

    override fun hover(at: Point) {
        route?.move(at, reach)
    }

    override fun lift(at: Point): Boolean {
        if (route == null) choice.lift(at, reach)
        return route == null
    }

    override fun carry(to: Point) = choice.carry(to)

    override fun letGo(how: Pressing) = choice.letGo(how.adds)

    private fun keep(rules: RuleBook) {
        document.openBoard?.let { document.change("Route a track", it.with(rules)) }
    }

    private fun keysOf(id: String) = keyActions.first { it.id == "$TOOLS.$id" }.defaults.map { it.text() }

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
