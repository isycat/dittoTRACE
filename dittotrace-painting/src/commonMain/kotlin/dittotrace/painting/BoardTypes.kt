package dittotrace.painting

import dittotrace.board.view.DrawnItem
import dittotrace.board.view.PadItem
import dittotrace.board.view.PlacedItem
import dittotrace.board.view.TrackItem
import dittotrace.board.view.ViaItem
import dittotrace.board.view.ZoneItem
import dittotrace.model.Layer

/** The types of things on a board that can be shown or not, whatever layers are. Holes go with their via or pad. */
enum class BoardType {
    TRACKS,
    VIAS,
    PADS,
    COPPER_AREAS,
    PART_OUTLINES,
    PART_NAMES,
    COURTYARDS,
    DRAWINGS,
}

/** Things that are drawn also where their type isn't shown: those with one of [handles], and all of one of [nets]. */
data class Kept(val handles: Set<Int> = emptySet(), val nets: Set<Int> = emptySet()) {
    operator fun contains(item: PlacedItem): Boolean = item.key.handle in handles || (item.net > 0 && item.net in nets)

    operator fun plus(other: Kept): Kept = Kept(handles + other.handles, nets + other.nets)

    companion object {
        val NOTHING: Kept = Kept()
    }
}

/** What this is shown with, or null for what only its layer hides: the edge of the board, and what is drawn in parts. */
internal val PlacedItem.type: BoardType?
    get() = when (this) {
        is TrackItem -> BoardType.TRACKS
        is ViaItem -> BoardType.VIAS
        is PadItem -> BoardType.PADS
        is ZoneItem -> BoardType.COPPER_AREAS
        is DrawnItem if isPartName -> BoardType.PART_NAMES
        is DrawnItem if parent == null && Layer.EDGE_CUTS !in layers -> BoardType.DRAWINGS
        else -> null
    }
