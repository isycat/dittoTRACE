package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.ItemKey
import dittotrace.board.editing.MoveItems
import dittotrace.board.handles.BlockDrag
import dittotrace.board.handles.BlockOptions
import dittotrace.board.handles.BlockRefusal
import dittotrace.board.handles.BlockStart
import dittotrace.board.rules.RuleBook
import dittotrace.board.snapping.BoardSnap
import dittotrace.board.snapping.BoardSnapping
import dittotrace.board.snapping.SnapQuery
import dittotrace.board.snapping.SnapTargets
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.routing.Router
import dittotrace.routing.RoutingSettings
import dittotrace.routing.changes
import dittotrace.snapping.EvenGrid
import dittotrace.snapping.SnapRange

/** The board with what was carried where it was let go, or null where it stays, with what there is to [say]. */
internal class Carried(val board: Board?, val say: String? = null)

/** Carries the [items] of the board of [rules], held at [from]. The tracks that lead to them follow. */
internal class Carrying(
    private val rules: RuleBook,
    val items: Set<Int>,
    private val from: Point,
    snaps: Snaps = Snaps(),
    /** Whether the tracks stay on what is carried. */
    private val tracksFollow: Boolean = true,
    routing: RoutingSettings = RoutingSettings(),
) {
    private val start: BlockStart = BlockDrag.start(rules, items.map { ItemKey(it) }, emptySet(), from, BlockOptions(routing = routing))

    /** Why this can't be carried, or null where it can. */
    val refusal: String? = when (start.refusal) {
        BlockRefusal.LOCKED -> "This is locked"
        BlockRefusal.NEIGHBOUR_LOCKED -> "A line that joins this is locked"
        else -> null
    }

    private val router: Router? get() = start.drag?.router?.takeIf { tracksFollow }

    /** The handles of what keeps its form on the way, which is all but the tracks and vias that the router draws. */
    val whole: Set<Int> = if (router == null) {
        items
    } else {
        items.filterTo(HashSet()) { !rules.facts.board.items[it].isTrackOrVia }
    }

    private val snapping = BoardSnapping(rules.facts.view, items.map { ItemKey(it) }, snaps.targets())
    private val grid = GRID.takeIf { snaps.grid }
    private val grip = snapping.dragOrigin(from, cornerReach = Int.MAX_VALUE)
    private var snapped: BoardSnap? = null

    /** Whether it lies on the grid now, and on nothing else that it came to. */
    var isOnGrid: Boolean = false
        private set

    /**
     * How far all goes when the pointer is at [to], where a pixel shows [pixel] of the board: the place, pad or corner by which it is held
     * comes onto the grid, or onto a pad or the end of a track that is near.
     */
    fun wayTo(to: Point, pixel: Double): Point {
        val new = snapping.snap(SnapQuery(grip.at + (to - from), SnapRange.of(pixel), grid, grip = grip), snapped)
        snapped = new
        isOnGrid = grid != null && new.items.isEmpty()
        return new.at - grip.at
    }

    /** The tracks and vias as they are [way] from where all began, and the ids of those that they stand for. */
    fun tracks(way: Point): Pair<List<RoutePiece>, Set<Uuid>> {
        val router = router ?: return NONE
        router.move(from + way)
        val changes = router.changes() ?: return NONE
        return changes.added.mapNotNull { it.piece(router) } to changes.removed
    }

    /** Lets go [way] from where all began. What comes too close to something there still goes there, and that is said. */
    fun letGo(way: Point): Carried {
        val drag = start.drag?.takeIf { tracksFollow } ?: return plain(way)
        val kept = drag.finish(way)
        if (kept.refusal != BlockRefusal.BREAKS_RULES) return Carried(kept.board, kept.refusal?.words())
        val forced = drag.finish(way, isForced = true)
        return Carried(forced.board, (forced.refusal ?: kept.refusal)?.words())
    }

    fun putBack() {
        start.drag?.cancel()
    }

    private fun plain(way: Point): Carried = when (val outcome = MoveItems(items, way).applyTo(rules.facts.board)) {
        is Outcome.Refused -> Carried(null, outcome.reason)
        is Outcome.Done -> Carried(outcome.design)
    }

    companion object {
        val NONE = emptyList<RoutePiece>() to emptySet<Uuid>()

        /** Points that are a tenth of a millimetre apart. */
        private val GRID = EvenGrid(Point(100_000, 100_000))

        private fun BlockRefusal.words(): String = when (this) {
            BlockRefusal.LOCKED -> "This is locked"
            BlockRefusal.NEIGHBOUR_LOCKED -> "A line that joins this is locked"
            BlockRefusal.CONSTRAINED -> "What it is tied to keeps it from going there"
            BlockRefusal.BREAKS_ZONE -> "The edge of the area would cross itself"
            BlockRefusal.BREAKS_OUTLINE -> "The edge of the board would not be closed"
            BlockRefusal.BREAKS_RULES -> "Too close to something there"
            BlockRefusal.NOTHING_THERE, BlockRefusal.NOT_DRAGGABLE, BlockRefusal.NOT_ROUTABLE -> "This can't be moved"
        }
    }
}
