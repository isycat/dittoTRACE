package dittotrace.app

import dittotrace.board.Barcode
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.BoardTextBox
import dittotrace.board.Dimension
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.NetItem
import dittotrace.board.Nets
import dittotrace.board.Track
import dittotrace.board.TrackArc
import dittotrace.board.TrackSegment
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.board.editing.Alike
import dittotrace.board.editing.ChangeItems
import dittotrace.board.editing.DeleteItems
import dittotrace.board.editing.Edge
import dittotrace.board.editing.FlipItems
import dittotrace.board.editing.Spread
import dittotrace.board.editing.Trait
import dittotrace.board.editing.TurnItems
import dittotrace.board.editing.withAligned
import dittotrace.board.editing.withSpread
import dittotrace.board.view.PlacedItem
import dittotrace.geometry.Angle
import dittotrace.geometry.Box
import dittotrace.geometry.Point

/** What the menus and keys of a board do with what is chosen on it. */
internal class ChoiceEdits(private val document: DesignDocument, private val choice: BoardChoice) {
    private val open get() = document.openBoard
    private val board: Board? get() = open?.view?.board
    private val placed: List<PlacedItem> get() = open?.placed(choice.items).orEmpty()
    private val footprints get() = placed.mapNotNull { it.item as? Footprint }
    private val middle: Point? get() = placed.map { it.box }.reduceOrNull(Box::merged)?.center

    val tracks: Set<Int>
        get() = placed.filter { it.item is Track || it.item is TrackArc }.mapTo(HashSet()) { it.key.handle }

    /** The nets that are chosen, or else those of what is chosen, those of its pads too. */
    val nets: Set<Int>
        get() = choice.nets.ifEmpty { netsOfItems }

    private val netsOfItems: Set<Int>
        get() = placed.flatMapTo(HashSet()) { item ->
            when (val it = item.item) {
                is Footprint -> it.pads.map { pad -> pad.net }
                is NetItem -> listOf(it.net)
                else -> emptyList()
            }
        } - Nets.NONE

    /** Whether all that is chosen is on the back. */
    val isOnBack: Boolean get() = footprints.run { isNotEmpty() && all { it.isOnBack } }
    val isLocked: Boolean get() = placed.run { isNotEmpty() && all { it.item.isLocked } }

    fun delete() = choice.edit(DeleteItems(choice.items))

    /** Turns the teardrops of the chosen pads and vias on or off, or all where nothing is chosen. */
    fun switchTeardrops() = board?.let { choice.keep("Teardrops", NewThings.withTeardrops(it, choice.items)) }

    fun turn() = middle?.let { choice.edit(TurnItems(choice.items, turningPoint(it), Angle.QUARTER)) }

    fun flip() = middle?.let { choice.edit(FlipItems(choice.items, turningPoint(it))) }

    /** One part turns around its own place, and several things around their middle. */
    private fun turningPoint(middle: Point) = (placed.singleOrNull()?.item as? Footprint)?.at ?: middle

    fun lock(isLocked: Boolean) =
        choice.edit(ChangeItems(placed.associate { it.key to it.item.locked(isLocked) }, if (isLocked) "Lock" else "Unlock"))

    fun lineUp(edge: Edge) = open?.run { choice.keep("Line up", view.withAligned(choice.items.map { ItemKey(it) }, edge)) }

    fun space(isAcross: Boolean) =
        open?.run { choice.keep("Space evenly", view.withSpread(choice.items.map { ItemKey(it) }, isAcross, Spread.GAPS)) }

    /** The part that alone is chosen, or null. */
    val part: Footprint? get() = footprints.singleOrNull().takeIf { choice.items.size == 1 }

    /** Brings the chosen part to [at], where tracks follow it if they are to. */
    fun place(at: Point) {
        val rules = open?.rules ?: return
        val way = at - (part ?: return).at
        val carrying = Carrying(rules, choice.items, Point.ZERO, document.sight.snaps, choice.tracksFollow, document.tools.routing)
        val result = if (carrying.refusal == null) carrying.letGo(way) else Carried(null, carrying.refusal)
        result.board?.let { board -> document.boardJoins.watch(choice.items) { choice.keep("Move", board) } }
        choice.refusal = result.say
    }

    fun turnTo(angle: Angle) = part?.let { choice.edit(TurnItems(choice.items, it.at, angle - it.transform.rotation)) }

    val traits: Set<Trait> get() = placed.firstOrNull()?.let { alike()?.traitsOf(it)?.keys }.orEmpty()

    /** Chooses everything of the same kind that has the same [trait] as the first thing that is chosen. */
    fun chooseAlike(trait: Trait) {
        val first = placed.firstOrNull() ?: return
        choice.choose(alike()?.find(first, setOf(Trait.KIND, trait)).orEmpty().mapTo(HashSet()) { it.key.handle })
    }

    private fun alike() = open?.let { Alike(it.view) }
}

private fun BoardItem.locked(isLocked: Boolean): BoardItem = when (this) {
    is Footprint -> copy(isLocked = isLocked)
    is TrackSegment -> copy(isLocked = isLocked)
    is TrackArc -> copy(isLocked = isLocked)
    is Via -> copy(isLocked = isLocked)
    is Zone -> copy(isLocked = isLocked)
    is BoardShape -> copy(isLocked = isLocked)
    is BoardText -> copy(isLocked = isLocked)
    is Barcode -> copy(isLocked = isLocked)
    is BoardTextBox -> copy(isLocked = isLocked)
    is Dimension -> copy(isLocked = isLocked)
    else -> this
}
