package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Command
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.project.withSchematic
import dittotrace.schematic.Group
import dittotrace.schematic.Schematic
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.connectionPoints
import dittotrace.schematic.editing.MoveItems
import dittotrace.schematic.editing.WireMoves
import dittotrace.schematic.editing.WirePull
import dittotrace.snapping.EvenGrid

/** Points that are half of a usual pin's length apart. All that connects lies on them. */
internal val SHEET_GRID = EvenGrid(Point(PITCH, PITCH))
internal const val PITCH = 12_700

/** What is chosen on the sheet that [document] shows, and the hand that chooses and carries it. */
internal class SheetChoice(private val document: DesignDocument) {
    private val sights get() = document.sheets

    /** The sheet in the view, or null before it is read. */
    val sheet: OpenSheet? get() = sights.shown
    private val sight: SheetSight? get() = sheet?.let { sights[it.view.path] }

    /** The handles of what is chosen. */
    val items: Set<Int> get() = sight?.chosen.orEmpty()

    /** The items that are chosen. */
    val chosen: List<SchematicItem> get() = sheet?.view?.file?.items?.let { all -> items.mapNotNull(all::find) }.orEmpty()

    /** The frame that is being drawn around things, from where it began to where the pointer is. */
    var frame: Pair<Point, Point>? by mutableStateOf(null)
        private set

    /** How far what is chosen has been carried, or null while it isn't. */
    var carried: Point? by mutableStateOf(null)
        private set

    /** The name that the carried one is over and would be swapped with, or null. */
    var swap: NameSwap? by mutableStateOf(null)
        private set

    /** Where the pointer carries things. */
    var pointer: Point by mutableStateOf(Point.ZERO)
        private set
    private var swaps: NameSwaps? = null

    /** Why the last edit was refused, or null where it was not. */
    var refusal: String? by mutableStateOf(null)

    /** Whether wires stay on what is carried, or let go of it. */
    var wiresFollow: Boolean by mutableStateOf(document.wishes[Wishes.Wish.WIRES_STAY])

    private var from = Point.ZERO
    private var grip = Point.ZERO
    private var base: Schematic? = null

    /** Chooses what is at [at] or, where that is chosen and it [adds], no longer. Where it alone was chosen, what lies under it is [next]. */
    fun press(at: Point, reach: Int, adds: Boolean = false, next: Boolean = false) {
        val found = found(at, reach)
        val item = if (next) found.getOrNull((found.indexOfFirst { it in items } + 1) % maxOf(1, found.size)) else found.firstOrNull()
        when {
            !adds -> choose(setOfNotNull(item))
            item != null -> choose(if (item in items) items - whole(item) else items + item)
        }
    }

    /** Lifts what is at [at], or begins a frame there where that is nothing. */
    fun lift(at: Point, reach: Int) {
        from = at
        val found = found(at, reach)
        if (found.isEmpty()) {
            frame = at to at
            return
        }
        if (found.none { it in items }) choose(setOf(found.first()))
        val file = sheet?.view?.file ?: return
        if (chosen.any { it.isLocked }) {
            refusal = "This is locked"
            return
        }
        // What connects comes onto the grid by the place that is nearest to the pointer.
        grip = chosen.flatMap(file::connectionPoints).minByOrNull { (it - at).run { dot(this) } } ?: SHEET_GRID.nearest(at)
        base = document.project.loadSchematic()
        carried = Point.ZERO
        swaps = sheet?.let { NameSwaps.of(it, items) }
    }

    fun carry(to: Point) {
        if (frame != null) frame = from to to
        val base = base ?: return
        val wasOver = swap
        val over = swaps?.at(to)
        swap = over
        pointer = to
        if (over == null) {
            moveTo(to, base, again = wasOver != null)
        } else if (over !== wasOver) {
            sights.trial = over.sheet
        }
    }

    /** Shows what is carried where the pointer brings it, also where it was there before if that is [again]. */
    private fun moveTo(to: Point, base: Schematic, again: Boolean) {
        val way = SHEET_GRID.nearest(grip + (to - from)) - grip
        if (way == carried && !again) return
        carried = way
        val moved = (move(way)?.applyTo(base) as? Outcome.Done)?.design ?: return
        sights.trial = sights.read?.with(moved)
    }

    private fun move(way: Point): Command<Schematic>? = sheet?.view?.place?.file?.let { path ->
        MoveItems(path, items, way, Uuid.random(), WireMoves(if (wiresFollow) WirePull.SQUARE else WirePull.NONE))
    }

    /** Lets go. A frame that was drawn to the right chooses what is inside, and one to the left all that it touches. */
    fun letGo(adds: Boolean = false) {
        val drawn = frame
        val over = swap
        val way = carried?.takeIf { it != Point.ZERO }
        val command = way?.let(::move)
        putBack()
        if (drawn != null) {
            val (start, end) = drawn
            val inside = sheet?.view?.hits(Box.ofCorners(start, end), whole = end.x >= start.x)?.toSet().orEmpty()
            choose(if (adds) items + inside else inside)
        } else if (over != null) {
            over.command?.let { edit(over.title, it) }
        } else if (command != null) {
            document.sheetJoins.watch { edit("Move", command) }
        }
    }

    /** Ends a frame, or puts what is carried back. Whether there was either. */
    fun putBack(): Boolean {
        val wasDragging = frame != null || carried != null
        frame = null
        carried = null
        base = null
        swaps = null
        swap = null
        sights.trial = null
        return wasDragging
    }

    /** Chooses [items], each with all that is in its group. */
    fun choose(items: Set<Int>) {
        refusal = null
        sight?.choose(items.flatMapTo(LinkedHashSet(), ::whole), document.sheets.partsShown)
    }

    /** [item] with the group that it is in, and all that is in that. */
    private fun whole(item: Int): Set<Int> {
        val all = sheet?.view?.file?.items ?: return setOf(item)
        var ids = setOf(all.find(item)?.id ?: return emptySet())
        val found = linkedSetOf(item)
        do {
            val before = found.size
            all.forEach { handle, other ->
                val isAround = other is Group && (other.id in ids || other.members.any { it in ids })
                if (isAround && found.add(handle)) ids = ids + other.id + other.members
            }
        } while (found.size > before)
        if (ids.size > 1) all.forEach { handle, other -> if (other.id in ids) found += handle }
        return found
    }

    /** Chooses what a right press at [at] is on, unless that is chosen already. Whether there is something. */
    fun pointAt(at: Point, reach: Int): Boolean {
        val found = found(at, reach)
        if (found.isNotEmpty() && found.none { it in items }) choose(setOf(found.first()))
        return found.isNotEmpty()
    }

    /** Does what [make] gives for the file of the sheet in the view, as one step that can be undone by that [name]. */
    fun edit(name: String, make: (path: String) -> Command<Schematic>) {
        sheet?.view?.place?.file?.let { edit(name, make(it)) }
    }

    private fun edit(name: String, command: Command<Schematic>) {
        val before = document.project.loadSchematic() ?: return
        when (val outcome = command.applyTo(before)) {
            is Outcome.Refused -> refusal = outcome.reason
            is Outcome.Done -> keep(name, outcome.design)
        }
    }

    /** Puts [schematic] in the place of the one there is, as one step that can be undone by that [name]. What is new on the sheet is given. */
    fun keep(name: String, schematic: Schematic): Set<Int> {
        refusal = null
        val before = document.project.loadSchematic()
        if (schematic === before) return emptySet()
        document.change(name, document.project.withSchematic(before?.let(schematic::withNetsKeptFrom) ?: schematic))
        val last = sheet
        val now = document.project.loadSchematic()?.let { last?.with(it) }
        sights.trial = now
        val items = now?.view?.file?.items ?: return emptySet()
        sight?.let { it.choose(it.chosen.filterTo(LinkedHashSet()) { item -> item in items }, sights.partsShown) }
        val new = LinkedHashSet<Int>()
        items.changesSince(last!!.view.file.items) { handle, old, _ -> if (old == null) new += handle }
        return new
    }

    /** What is at [at], as on a board: what is hit goes before what is only within [reach], and of each the smallest is first. */
    fun found(at: Point, reach: Int): List<Int> = sheet?.view?.run {
        val hit = hits(at).toSet()
        hits(at, reach).sortedWith(compareBy({ it !in hit }, { item -> box(item).run { width * height } }))
    }.orEmpty()
}
