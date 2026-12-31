package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.ItemKey
import dittotrace.board.view.PlacedItem
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Command
import dittotrace.model.Outcome
import dittotrace.model.Uuid

/** What is chosen on the board of [document], and the hand that chooses and carries it. */
internal class BoardChoice(private val document: DesignDocument) {
    val picker = BoardPicker(document)

    /** The handles of what is chosen. A press on a part of a footprint chooses all of that. */
    var items: Set<Int> by mutableStateOf(emptySet())
        private set

    /** The frame that is being drawn around things, from where it began to where the pointer is. */
    var frame: Pair<Point, Point>? by mutableStateOf(null)
        private set

    /** How far what is chosen has been carried, or null while it isn't. */
    var carried: Point? by mutableStateOf(null)
        private set

    /** The tracks that lead to what is carried as they are now, and the ids of those that they stand for. */
    var tracks: Pair<List<RoutePiece>, Set<Uuid>> by mutableStateOf(Carrying.NONE)
        private set

    /** What carries it, while it is carried. */
    var carrying: Carrying? by mutableStateOf(null)
        private set

    /** Why the last edit was refused, or null where it was not. */
    var refusal: String? by mutableStateOf(null)

    /** The nets that were chosen by their names, until something on the board is pressed. */
    var nets: Set<Int> by mutableStateOf(emptySet())

    /** Whether tracks stay on what is carried, or let go of it. */
    var tracksFollow: Boolean by mutableStateOf(document.wishes[Wishes.Wish.TRACKS_STAY])

    /** Which pad of the one part that is chosen is meant, or null for all of the part. */
    var pad: Int? by mutableStateOf(null)
        private set

    private var from = Point.ZERO

    /**
     * Chooses what is at [at] or, where that is chosen and [adds], no longer. What is chosen already leads to what lies under it with
     * [next], and to the pad there with [goesIn], also under the end of a track.
     */
    fun press(at: Point, reach: Int, adds: Boolean = false, next: Boolean = false, goesIn: Boolean = false) {
        nets = emptySet()
        refusal = null
        val found = picker.at(at, reach)
        if (next) {
            // The pads of a part come right after it.
            val all = found.flatMap { item -> listOfNotNull(item to null, picker.padAt(at, item)?.let { item to it }) }
            val now = all.indexOf(items.firstOrNull { it in found } to pad)
            val (item, inside) = all.getOrNull(if (all.isEmpty()) 0 else (now + 1) % all.size) ?: (null to null)
            pad = inside
            items = item?.let { if (inside != null) setOf(it) else picker.pressed(it, items) }.orEmpty()
            return
        }
        val item = found.firstOrNull()
        val inside = if (goesIn && !adds) picker.padUnder(at, reach, items) else null
        pad = inside?.second
        if (inside != null) {
            items = setOf(inside.first)
            return
        }
        val whole = item?.let(picker::together).orEmpty()
        items = when {
            adds && item == null -> items
            adds && item!! in items -> items - whole
            adds -> items + whole
            else -> item?.let { picker.pressed(it, items) }.orEmpty()
        }
    }

    /** Lifts what is at [at], or begins a frame there where that is nothing. */
    fun lift(at: Point, reach: Int) {
        from = at
        pad = null
        val found = picker.at(at, reach)
        if (found.isEmpty()) {
            frame = at to at
        } else {
            if (found.none { it in items }) items = picker.together(found.first())
            takeInHand(at, button = true)
        }
    }

    /** Whether what is chosen follows the pointer with no button held, until the next press. */
    var isInHand: Boolean by mutableStateOf(false)
        private set

    /** Where the pointer is while no button is held. */
    var pointer: Point = Point.ZERO

    /** Lifts what is chosen at [at]. With no [button] held it follows the pointer until the next press. */
    fun takeInHand(at: Point = pointer, button: Boolean = false) {
        from = at
        val rules = document.openBoard?.rules ?: return
        val new = Carrying(rules, items, at, document.sight.snaps, tracksFollow, document.tools.routing)
        refusal = new.refusal
        if (new.refusal == null) {
            carrying = new
            carried = Point.ZERO
            isInHand = !button
        }
    }

    fun carry(to: Point) {
        if (frame != null) {
            frame = from to to
        } else if (carried != null) {
            val way = carrying?.wayTo(to, document.sight.eye?.run { scale * units } ?: 1.0) ?: return
            carried = way
            tracks = carrying?.tracks(way) ?: Carrying.NONE
        }
    }

    /** Lets go. A frame that was drawn to the right chooses what is inside, and one to the left all that it touches. */
    fun letGo(adds: Boolean = false) {
        val placed = placing
        placing = null
        val (start, end) = frame ?: (null to null)
        val way = carried?.takeIf { it != Point.ZERO }
        val result = way?.let { carrying?.letGo(it) }
        putBack()
        if (start != null && end != null) {
            val isWhole = (end.x >= start.x) != document.sight.showing.isFromBack
            val inside = picker.inside(Box.ofCorners(start, end), isWhole)
            items = if (adds) items + inside else inside
        } else if (result != null) {
            result.board?.let { board -> document.boardJoins.watch(items) { document.keepMoved(board, placed) } }
            refusal = result.say
        }
    }

    /** What the step is called that put what is in the hand on the board, or null where it was there before. */
    var placing: String? = null

    /** Ends a frame, or puts what is carried back. Whether there was either. */
    fun putBack(): Boolean {
        isInHand = false
        val wasDragging = frame != null || carried != null
        carrying?.putBack()
        frame = null
        carried = null
        carrying = null
        tracks = Carrying.NONE
        if (placing != null) {
            placing = null
            items = emptySet()
            document.undo.undo()
        }
        return wasDragging
    }

    fun choose(items: Set<Int>, pad: Int? = null) {
        this.pad = pad
        this.items = items
        nets = emptySet()
        refusal = null
        // Teardrops among them can have been made anew by the edit that put them there.
        view?.board?.let(::keepIn)
    }

    /** Chooses what a right press at [at] is on, unless that is chosen already, as a copper area can be. Whether there is something. */
    fun pointAt(at: Point, reach: Int): Boolean {
        val found = picker.at(at, reach).ifEmpty { picker.areasAt(at).filter { it in items } }
        if (found.isNotEmpty() && found.none { it in items }) choose(picker.together(found.first()))
        return found.isNotEmpty()
    }

    /** Puts [board] in the place of the one there is, as one step that can be undone by that [name]. */
    fun keep(name: String, board: Board) {
        refusal = null
        if (board === view?.board) return
        document.openBoard?.let { document.change(name, it.with(it.rules.after(board))) }
        keepIn(view?.board ?: board)
    }

    /** Lets go of what is not on [board], as after an undo. */
    fun keepIn(board: Board) {
        if (items.any { it !in board.items }) items = items.filterTo(HashSet()) { it in board.items }
    }

    val view get() = document.openBoard?.view
}

/** Takes what was just put on the board at [at] by the step [name] in the hand. Put back, it goes from the board again. */
internal fun BoardChoice.takeNew(name: String, at: Point) {
    takeInHand(at)
    placing = name.takeIf { isInHand }
}

/** Keeps [board] after a move. Something new that is [placed] by that name comes to its place in the step that put it on the board. */
private fun DesignDocument.keepMoved(board: Board, placed: String?) {
    if (placed == null) return tools.choice.keep("Move", board)
    val chosen = tools.choice.items
    undo.undo()
    tools.choice.keep(placed, board)
    tools.choice.choose(chosen)
}

/** Does [command] to the board as one step that can be undone. What is locked refuses it, which is then said. */
internal fun BoardChoice.edit(command: Command<Board>) {
    val before = view?.board ?: return
    when (val outcome = command.applyTo(before)) {
        is Outcome.Refused -> refusal = outcome.reason
        is Outcome.Done -> {
            refusal = null
            if (outcome.design !== before) keep(command.name, outcome.design)
        }
    }
}

/** Says that the board in the view can't be changed. */
internal fun BoardChoice.refuseLocked() {
    refusal = IS_LOCKED
}

internal const val IS_LOCKED = "Board is locked"

/** What [handles] name, each footprint as one. */
internal fun OpenBoard.placed(handles: Set<Int>): List<PlacedItem> = handles.mapNotNull { view[ItemKey(it)] }
