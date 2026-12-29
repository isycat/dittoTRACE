package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.Footprint
import dittotrace.board.Group
import dittotrace.board.ItemKey
import dittotrace.board.LayerItem
import dittotrace.board.NetItem
import dittotrace.board.Track
import dittotrace.board.Via
import dittotrace.board.channels.BlockLayout
import dittotrace.board.channels.Channels
import dittotrace.board.checks.FootprintLibraries
import dittotrace.board.edited
import dittotrace.board.editing.MoveItems
import dittotrace.board.editing.PastedReferences
import dittotrace.board.editing.Pasting
import dittotrace.board.editing.TurnItems
import dittotrace.board.editing.grouped
import dittotrace.board.editing.withPasted
import dittotrace.board.rules.BoardFacts
import dittotrace.board.sync.BoardUpdate
import dittotrace.board.sync.BoardUpdateOptions
import dittotrace.board.sync.ChangeId
import dittotrace.board.view.BoardTexts
import dittotrace.board.view.BoardView
import dittotrace.footprint.libraries.forLibrary
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.rotated
import dittotrace.geometry.squaredDistanceTo
import dittotrace.model.LibraryId
import dittotrace.model.Lookup
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.model.compareNatural
import dittotrace.netlist.NetlistSource
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.updated
import dittotrace.project.withBoards
import dittotrace.project.withSchematic
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.connectivity.Connectivity
import dittotrace.schematic.editing.PasteItems
import dittotrace.schematic.editing.UpdateBlock
import dittotrace.schematic.editing.asFragment
import dittotrace.schematic.editing.blockChanges
import dittotrace.schematic.editing.grouped
import dittotrace.schematic.view.SheetView
import kotlin.random.Random
import dittotrace.schematic.Group as SheetGroup

internal fun Board.partsOf(group: Uuid): List<Footprint> =
    handles[group]?.let { membersOf(it) }.orEmpty().mapNotNull { items.find(it) as? Footprint }

/** Whether the [group] is on this board as it is on [other], but for what rounding does. */
internal fun Board.isLike(other: Board, group: Uuid): Boolean {
    val left = other.looks(group).toMutableList()
    return looks(group).all { look ->
        left.indexOfFirst { it.isNear(look) }.also { if (it >= 0) left.removeAt(it) } >= 0
    } && left.isEmpty()
}

private fun Board.looks(group: Uuid): List<Look> = handles[group]?.let { membersOf(it) }.orEmpty().mapNotNull { at ->
    when (val item = items.find(at)) {
        is Footprint -> Look(listOf(item.source.name, item.isOnBack, item.transform.rotation), listOf(item.at))
        is Track -> Look(listOf(item.layer, item.width), listOf(item.start, item.end).sortedWith(compareBy({ it.x }, { it.y })))
        is Via -> Look(listOf(item.layers), listOf(item.at))
        is Group, null -> null
        else -> Look(listOf(item::class, (item as? LayerItem)?.layer), emptyList())
    }
}

/** What is alike of two items on a board, and where they are. */
private class Look(private val what: List<Any?>, private val at: List<Point>) {
    fun isNear(other: Look): Boolean = what == other.what && at.size == other.at.size &&
        (at.zip(other.at).all { (a, b) -> a.isBy(b) } || at.zip(other.at.asReversed()).all { (a, b) -> a.isBy(b) })

    private fun Point.isBy(other: Point) = squaredDistanceTo(other) <= ROUNDING * ROUNDING
}

/** How far something may lie from where the block has it, in nanometres. */
private const val ROUNDING = 1_000L
