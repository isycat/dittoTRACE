package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Answer
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Prompt
import dittotrace.schematic.Schematic
import dittotrace.schematic.connectivity.NetForecast
import dittotrace.schematic.connectivity.NetJoin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A drag of [what], which was [on] some nets, that made the second of [states] of the first by the [edit]. */
internal class NetDrag(val what: String, val on: Set<String>, val states: Pair<Schematic, Schematic>, val edit: Any?)

/** Asks about nets that a drag on the sheet made one. */
internal class SheetJoins(private val document: DesignDocument) {
    private val forecast = NetForecast(ComputerClock)

    /** A drag right after another begins while the look at the last one still goes on, and the forecast is for one at a time. */
    private val turn = Mutex()

    /** The last drag, until it is answered for. */
    var drag: NetDrag? by mutableStateOf(null)

    /** What the last drag joined. */
    var joined: NetJoin? by mutableStateOf(null)
        private set

    /** The last drag, where it joined something that waits for an answer. */
    val asked: NetDrag? get() = drag?.takeIf { joined != null }

    /** Asks about what [edit] joins, which puts the chosen things elsewhere. */
    fun watch(edit: () -> Unit) {
        if (!document.wishes[Wishes.Wish.ASKS_TO_JOIN]) return edit()
        val items = document.sheetTools.choice.items
        val before = document.project.loadSchematic()
        val on = items.flatMapTo(HashSet(), document.sheets::netsOf)
        edit()
        val then = document.project.loadSchematic()
        if (before == null || then == null || before === then) return
        val what = document.sheets.shown?.nameOf(items.singleOrNull()) ?: "What you moved"
        drag = NetDrag(what, on, before to then, document.lastEdit)
    }

    /** Finds out what [drag] joined. */
    suspend fun look(drag: NetDrag) {
        joined = null
        joined = withContext(Background) { turn.withLock { forecast.joins(drag.states.first, drag.states.second).firstOrNull() } }
    }

    /** Leaves the nets joined. That is said for the boards too. */
    fun join() {
        joined?.nets?.let(document.leftovers::agree)
        leave()
    }

    fun leave() {
        drag = null
        joined = null
    }

    fun takeBack() {
        if (drag?.edit === document.lastEdit) document.undo.undo()
        leave()
    }
}

/** The question whether nets shall be one that the last drag joined. Any other edit leaves them joined. */
@Composable
internal fun JoinQuestion(document: DesignDocument, modifier: Modifier) {
    val joins = document.sheetJoins
    val drag = joins.drag ?: return
    LaunchedEffect(drag) { joins.look(drag) }
    LaunchedEffect(document.project) { if (document.lastEdit !== drag.edit) joins.leave() }
    if (document.questions.now !== drag) return
    val nets = joins.joined?.nets?.sortedBy { it !in drag.on }?.map { it.removePrefix("/") } ?: return
    Prompt(
        "Join ${nets.dropLast(1).joinToString(", ")} and ${nets.last()}?",
        listOf(Answer("Undo", onClick = joins::takeBack), Answer("Join them", onClick = joins::join)),
        modifier,
        about = "${drag.what} now touches a wire of ${nets.last()}",
        icon = DittoIcons.Warning,
    )
}
