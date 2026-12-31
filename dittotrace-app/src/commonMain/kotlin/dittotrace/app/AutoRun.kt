package dittotrace.app

import dittotrace.autorouting.AutoRouteOptions
import dittotrace.autorouting.AutoRouteResult
import dittotrace.autorouting.AutoRouteStatus
import dittotrace.autorouting.AutoRouter
import dittotrace.board.Board
import dittotrace.board.NetItem
import dittotrace.board.Track
import dittotrace.board.TrackArc
import dittotrace.board.TrackSegment
import dittotrace.board.Via
import dittotrace.geometry.squaredDistanceTo
import dittotrace.model.Uuid
import dittotrace.work.StopSign
import kotlin.math.sqrt

/** The tracks and vias of a run so far, and the ids of those of before that it took [away]. */
internal class NewCopper(val pieces: List<RoutePiece>, val away: Set<Uuid>) {
    companion object {
        val NONE = NewCopper(emptyList(), emptySet())
    }
}

/** How far a run is, with what it has laid. */
internal class AutoNews(
    val stage: AutoRouteStatus.Stage,
    val wanted: Int,
    val open: Int,
    val vias: Int,
    val faults: Int,
    private val board: BoardSoFar,
) {
    val copper: NewCopper get() = board.copper
    val left: StillToRoute get() = board.left
}

/** What a run has done to a board: the [copper] that it has laid, and what is [left] to be routed. */
internal class BoardSoFar(val copper: NewCopper, val left: StillToRoute)

/** What came of a run, with the board that is [after] it. What the [result] names is on that board. */
internal class AutoEnd(val after: OpenBoard, val result: AutoRouteResult)

/**
 * Traces nets of [open] by itself without holding up the window, and [hear]s how far it is. Once it [isStopped] it ends with what is
 * there. Where it runs in a page it works beside that, as a page has one thread.
 */
internal expect suspend fun traceBeside(
    open: OpenBoard,
    options: AutoRouteOptions,
    isStopped: () -> Boolean,
    hear: (AutoNews) -> Unit,
): AutoEnd

/** Traces nets of [open] in the thread that asks. */
internal fun traceHere(open: OpenBoard, options: AutoRouteOptions, isStopped: () -> Boolean, hear: (AutoRouteStatus) -> Unit): AutoEnd {
    val result = AutoRouter(open.rules, options, StopSign { isStopped() }, listener = hear).run()
    return AutoEnd(open.withFilled(open.rules.after(result.board)), result)
}

internal fun AutoRouteStatus.newsSince(before: Board, left: StillToRoute) =
    AutoNews(stage, wanted, open, vias, faults, BoardSoFar(board.newCopperSince(before), left))

/** What of the copper of this board was not on it [before]. */
private fun Board.newCopperSince(before: Board): NewCopper {
    val old = before.items
    val pieces = ArrayList<RoutePiece>()
    items.forEach { handle, item -> if (old.find(handle) !== item) item.piece()?.let(pieces::add) }
    val away = HashSet<Uuid>()
    old.forEach { handle, item -> if (item.isTrackOrVia && items.find(handle) !== item) away += item.id }
    return NewCopper(pieces, away)
}

private fun Any.piece(): RoutePiece? = when (this) {
    is TrackSegment -> RoutePiece(layer, listOf(start, end), width, isOwn = true)
    is TrackArc -> RoutePiece(layer, listOf(start, mid, end), width, isOwn = true)
    is Via -> RoutePiece(null, listOf(at), stack.main.size.x, isOwn = true, stack.drill?.size?.x ?: 0)
    else -> null
}

/** How long the tracks are that are on this board and were not on it [before]. */
internal fun Board.tracedSince(before: Board): Double {
    val old = HashSet<Uuid>()
    before.items.forEach { _, item -> if (item is Track) old += (item as NetItem).id }
    var sum = 0.0
    items.forEach { _, item ->
        if (item is Track && (item as NetItem).id !in old) sum += sqrt(item.start.squaredDistanceTo(item.end).toDouble())
    }
    return sum
}
