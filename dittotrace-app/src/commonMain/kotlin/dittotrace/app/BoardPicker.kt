package dittotrace.app

import dittotrace.board.ItemKey
import dittotrace.board.Zone
import dittotrace.board.view.PickFilter
import dittotrace.board.view.pick
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.covers
import dittotrace.model.LayerSet
import dittotrace.model.topToBottom

/** Finds what a click or a frame on the board of [document] means. */
internal class BoardPicker(private val document: DesignDocument) {
    /** Which kinds of things clicks choose. */
    val kinds = ClickKinds()
    private val view get() = document.openBoard?.view
    private val filter get() = PickFilter(layers = LayerSet.ALL - LayerSet.of(document.sight.showing.hidden))

    /** The handles of what is at [at], what a press means first. Things up to [reach] away count as hit. */
    fun at(at: Point, reach: Int): List<Int> {
        val all = view?.pick(at, reach, document.sight.layer, filter, document.sight.showing.isFromBack).orEmpty().filter(kinds::allows)
        // Without a layer that goes first, it is the smallest thing.
        val sorted = if (document.wishes[Wishes.Wish.FRONT_FIRST]) all else all.sortedBy { it.box.width * it.box.height }
        return sorted.map { it.key.handle }.distinct() - document.drawings.away
    }

    /**
     * The copper area whose copper is seen at [at], or null. [at] finds one only by its edge, so that what is dragged on the copper is a
     * frame and not the area.
     */
    fun areaAt(at: Point): Int? {
        val showing = document.sight.showing
        val view = view?.takeIf { showing.hasAreas } ?: return null
        val seen = filter.layers.topToBottom().let { if (showing.isFromBack) it.asReversed() else it }
        return (listOf(document.sight.layer) + seen).firstNotNullOfOrNull { layer ->
            view.board.all<Zone>().filter { layer in it.layers && it.fills[layer]?.polygons?.covers(at) == true }
                .map { view.board.handles.getValue(it.id) }.firstOrNull { view[ItemKey(it)]?.let(kinds::allows) == true }
        }
    }

    /** What is in [area], where [isWhole] with all of itself. */
    fun inside(area: Box, isWhole: Boolean): Set<Int> =
        view?.pick(area, isWhole, filter).orEmpty().filter(kinds::allows).flatMapTo(HashSet()) { together(it.key.handle) } -
            document.drawings.away

    /** The thing at [handle] with all that is grouped with it. */
    fun together(handle: Int): Set<Int> {
        val board = view?.board ?: return setOf(handle)
        return board.groupsOf(handle).lastOrNull()?.let(board::membersOf) ?: setOf(handle)
    }

    /** Which pad of the footprint [part] is at [at], or null. */
    fun padAt(at: Point, part: Int): Int? =
        view?.at(at)?.firstOrNull { it.key.handle == part && it.key.part == ItemKey.Part.PAD }?.key?.index
}
