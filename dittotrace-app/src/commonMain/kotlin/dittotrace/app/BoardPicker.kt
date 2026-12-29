package dittotrace.app

import dittotrace.board.ItemKey
import dittotrace.board.view.PickFilter
import dittotrace.board.view.pick
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.LayerSet

/** Finds what a click or a frame on the board of [document] means. */
internal class BoardPicker(private val document: DesignDocument) {
    private val view get() = document.openBoard?.view
    private val filter get() = PickFilter(layers = LayerSet.ALL - LayerSet.of(document.sight.showing.hidden))

    /** The handles of what is at [at], what a press means first. Things up to [reach] away count as hit. */
    fun at(at: Point, reach: Int): List<Int> {
        val all = view?.pick(at, reach, document.sight.layer, filter, document.sight.showing.isFromBack).orEmpty()
        // Without a layer that goes first, it is the smallest thing.
        val sorted = if (document.wishes[Wishes.Wish.FRONT_FIRST]) all else all.sortedBy { it.box.width * it.box.height }
        return sorted.map { it.key.handle }.distinct()
    }

    /** What is in [area], where [isWhole] with all of itself. */
    fun inside(area: Box, isWhole: Boolean): Set<Int> = view?.pick(area, isWhole, filter).orEmpty().mapTo(HashSet()) { it.key.handle }

    /** Which pad of the footprint [part] is at [at], or null. */
    fun padAt(at: Point, part: Int): Int? =
        view?.at(at)?.firstOrNull { it.key.handle == part && it.key.part == ItemKey.Part.PAD }?.key?.index
}
