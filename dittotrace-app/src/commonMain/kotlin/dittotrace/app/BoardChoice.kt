package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.ItemKey
import dittotrace.board.editing.DeleteItems
import dittotrace.board.editing.MoveItems
import dittotrace.board.view.PickFilter
import dittotrace.board.view.PlacedItem
import dittotrace.board.view.pick
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Command
import dittotrace.model.LayerSet
import dittotrace.model.Outcome

/** What is chosen on the board of [document], and the hand that chooses and carries it. */
internal class BoardChoice(private val document: DesignDocument) {
    /** The handles of what is chosen. A press on a part of a footprint chooses all of that. */
    var items: Set<Int> by mutableStateOf(emptySet())
        private set

    /** The frame that is being drawn around things, from where it began to where the pointer is. */
    var frame: Pair<Point, Point>? by mutableStateOf(null)
        private set

    /** How far what is chosen has been carried, or null while it isn't. */
    var carried: Point? by mutableStateOf(null)
        private set

    /** Why the last edit was refused, or null where it was not. */
    var refusal: String? by mutableStateOf(null)
        private set

    private var from = Point.ZERO

    /** Chooses what is at [at] or, where that is chosen and [adds], no longer. Where it alone was chosen, what lies under it is [next]. */
    fun press(at: Point, reach: Int, adds: Boolean = false, next: Boolean = false) {
        val found = found(at, reach)
        val item = if (next) {
            found.getOrNull(
                (
                    found.indexOfFirst {
                        it in items
                    } + 1
                    ).takeIf { it < found.size } ?: 0,
            )
        } else {
            found.firstOrNull()
        }
        refusal = null
        items = when {
            adds && item == null -> items
            adds && item!! in items -> items - item
            adds -> items + item!!
            else -> setOfNotNull(item)
        }
    }

    /** Lifts what is at [at], or begins a frame there where that is nothing. */
    fun lift(at: Point, reach: Int) {
        from = at
        val found = found(at, reach)
        if (found.isEmpty()) {
            frame = at to at
        } else {
            if (found.none { it in items }) items = setOf(found.first())
            carried = Point.ZERO
        }
    }

    fun carry(to: Point) {
        if (frame != null) {
            frame = from to to
        } else if (carried != null) {
            carried = to - from
        }
    }

    /** Lets go. A frame that was drawn to the right chooses what is inside, and one to the left all that it touches. */
    fun letGo(adds: Boolean = false) {
        val (start, end) = frame ?: (null to null)
        val way = carried
        putBack()
        if (start != null && end != null) {
            val isWhole = (end.x >= start.x) != document.sight.showing.isFromBack
            val inside = view?.pick(Box.ofCorners(start, end), isWhole, filter()).orEmpty().mapTo(HashSet()) { it.key.handle }
            items = if (adds) items + inside else inside
        } else if (way != null && way != Point.ZERO) {
            edit(MoveItems(items, way))
        }
    }

    /** Ends a frame, or puts what is carried back. Whether there was either. */
    fun putBack(): Boolean {
        val wasDragging = frame != null || carried != null
        frame = null
        carried = null
        return wasDragging
    }

    fun clear() {
        items = emptySet()
        refusal = null
    }

    fun delete() = edit(DeleteItems(items))

    /** Does [command] to the board as one step that can be undone. What is locked refuses it, which is then said. */
    fun edit(command: Command<Board>) {
        val open = document.openBoard ?: return
        val before = open.view.board
        when (val outcome = command.applyTo(before)) {
            is Outcome.Refused -> refusal = outcome.reason
            is Outcome.Done -> {
                refusal = null
                if (outcome.design !== before) document.change(command.name, open.with(open.rules.after(outcome.design)))
                keepIn(outcome.design)
            }
        }
    }

    /** Lets go of what is not on [board], as after an undo. */
    fun keepIn(board: Board) {
        if (items.any { it !in board.items }) items = items.filterTo(HashSet()) { it in board.items }
    }

    private val view get() = document.openBoard?.view

    private fun filter(): PickFilter {
        val hidden = LayerSet.of(document.sight.showing.hidden)
        return PickFilter(layers = LayerSet.ALL - hidden)
    }

    private fun found(at: Point, reach: Int): List<Int> =
        view?.pick(at, reach, document.sight.layer, filter(), document.sight.showing.isFromBack).orEmpty().map { it.key.handle }.distinct()
}

/** What [handles] name, each footprint as one. */
internal fun OpenBoard.placed(handles: Set<Int>): List<PlacedItem> = handles.mapNotNull { view[ItemKey(it)] }
