package dittotrace.app

import dittotrace.board.BoardText
import dittotrace.board.ItemKey
import dittotrace.board.Track
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.board.view.BoardView
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PlacedItem
import dittotrace.geometry.Box
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.Point
import dittotrace.geometry.PolygonSet
import dittotrace.geometry.Polyline
import dittotrace.geometry.convexHull
import dittotrace.geometry.covers
import dittotrace.model.Layer
import dittotrace.model.LayerSet
import dittotrace.painting.BoardPainting
import dittotrace.painting.Showing

/**
 * Finds what a click or a frame on the board of [document] means, among what is drawn. As in KiCad, a part is found by all that is drawn of
 * it, and within the smallest outline without a dent around that, but for its texts and notes.
 */
internal class BoardPicker(private val document: DesignDocument) {
    /** Which kinds of things clicks choose. */
    val kinds = ClickKinds()
    private val view get() = document.openBoard?.view
    private val painting get() = document.openBoard?.painting
    private val showing get() = document.sight.showing
    private var bodies = Bodies(null, null)

    /** The handles of what is at [at], what a press means first. Things up to [reach] away count as hit. */
    fun at(at: Point, reach: Int): List<Int> = pieces(at, reach).map { it.key.handle }.distinct()

    /**
     * The things and pieces of parts that are at [at] or up to [reach] away, what a press means first: what is right there before what
     * is near, parts as wholes after what lies in them, and on the layers from the one that is worked on down.
     */
    fun pieces(at: Point, reach: Int): List<PlacedItem> {
        val view = view ?: return emptyList()
        val painting = painting ?: return emptyList()
        val front = document.sight.layer

        fun depth(item: PlacedItem): Int = painting.layersOf(item, showing).let { layers ->
            if (front in layers) -1 else layers.firstOrNull()?.let { painting.depth(it, showing) } ?: Int.MAX_VALUE
        }

        fun found(reach: Int) = view.at(at, reach).filter { isHit(it, at, reach) }.let { all ->
            // Without a layer that goes first, it is the smallest thing.
            if (document.wishes[Wishes.Wish.FRONT_FIRST]) {
                all.sortedWith(compareBy({ it is FootprintItem }, ::depth, { it.size }))
            } else {
                all.sortedWith(compareBy({ it is FootprintItem }, { it.size }))
            }
        }
        val exact = found(0)
        val keys = exact.mapTo(HashSet()) { it.key }
        return exact + found(reach).filter { it.key !in keys }
    }

    private fun isHit(item: PlacedItem, at: Point, reach: Int): Boolean = isThere(item) &&
        if (item is FootprintItem) body(item)?.outline?.collides(at, reach) == true else painting?.draws(item, showing) == true

    /** Whether [item] is one that clicks choose, and not away while a drawing is looked at. */
    private fun isThere(item: PlacedItem) = kinds.allows(item) && item.key.handle !in document.drawings.away

    /** What is drawn of [part] but for texts and notes, or null where that is nothing. */
    fun body(part: FootprintItem): Body? {
        if (bodies.view !== view || bodies.showing != showing) bodies = Bodies(view, showing)
        val painting = painting ?: return null
        return bodies.of.getOrPut(part) { Body.of(part, painting, showing) ?: Body.NONE }.takeIf { it !== Body.NONE }
    }

    /**
     * The copper areas whose copper is at [at] on a layer that is shown, the nearest first. A press chooses one only by its edge, so
     * these are for the list of a press held still.
     */
    fun areasAt(at: Point): List<Int> {
        val view = view ?: return emptyList()
        val painting = painting ?: return emptyList()
        val zones = view.board.all<Zone>().mapNotNull { view[ItemKey(view.board.handles.getValue(it.id))] }.filter(::isThere)
            .associateWith { painting.layersOf(it, showing) }.filterValues { it.isNotEmpty() }
        val front = document.sight.layer
        val layers = zones.values.flatten().distinct().sortedBy { if (it == front) -1 else painting.depth(it, showing) }
        return layers.flatMap { layer ->
            zones.filter { (item, on) -> layer in on && (item.item as Zone).fills[layer]?.polygons?.covers(at) == true }.keys
        }.map { it.key.handle }.distinct()
    }

    /** What is in [area] of what is drawn: with [isWhole] all of it, and else a piece. Of a part neither its texts nor its notes count. */
    fun inside(area: Box, isWhole: Boolean): Set<Int> {
        val view = view ?: return emptySet()
        val painting = painting ?: return emptySet()
        return view.inside(area, whole = false).filter(::isThere).filter { item ->
            when {
                item is FootprintItem -> isWhole && body(item)?.box?.let { it in area } == true
                item.parent != null -> !isWhole && item.isOfBody && painting.draws(item, showing)
                else -> painting.draws(item, showing) && (!isWhole || item.isIn(area, whole = true))
            }
        }.flatMapTo(HashSet()) { together(it.key.handle) } - document.drawings.away
    }

    /** The thing at [handle] with all that is grouped with it. */
    fun together(handle: Int): Set<Int> {
        val board = view?.board ?: return setOf(handle)
        return board.groupsOf(handle).lastOrNull()?.let(board::membersOf) ?: setOf(handle)
    }

    /** What a press on [item] chooses: all that is grouped with it, and where that is among the [chosen] already the thing itself. */
    fun pressed(item: Int, chosen: Set<Int>): Set<Int> = if (item in chosen) setOf(item) else together(item)

    /** Which pad of the footprint [part] is at [at], or null. */
    fun padAt(at: Point, part: Int): Int? =
        view?.at(at)?.firstOrNull { it.key.handle == part && it.key.part == ItemKey.Part.PAD }?.key?.index

    /**
     * The part with the pad that is meant by going into what is at [at] where that alone is [chosen], and which pad: its own, or that
     * under a track.
     */
    fun padUnder(at: Point, reach: Int, chosen: Set<Int>): Pair<Int, Int>? {
        val found = pieces(at, reach)
        val first = found.firstOrNull()?.takeIf { it.key.handle == chosen.singleOrNull() } ?: return null
        padAt(at, first.key.handle)?.let { return first.key.handle to it }
        val pad = found.takeIf { first.item.isTrackOrVia }?.find { it.key.part == ItemKey.Part.PAD && it.covers(at) }
        return pad?.run { key.handle to key.index }
    }

    /** What is drawn of a part: the [outline] around it, and its [box]. */
    class Body(val outline: Polyline, val box: Box) {
        companion object {
            val NONE = Body(Polyline(closed = true), Box.EMPTY)

            fun of(part: FootprintItem, painting: BoardPainting, showing: Showing): Body? {
                val all = PolygonSet()
                for (piece in part.parts) {
                    if (!piece.isOfBody) continue
                    painting.layersOf(piece, showing).forEach { piece.addTo(all, it, 0, ACCURACY, ErrorSide.OUTSIDE) }
                    piece.hole?.addTo(all, ACCURACY, ErrorSide.OUTSIDE)
                }
                val hull = all.convexHull()
                return if (hull.size == 0) null else Polyline(hull, closed = true).let { Body(it, it.box) }
            }
        }
    }

    private class Bodies(val view: BoardView?, val showing: Showing?) {
        val of = HashMap<FootprintItem, Body>()
    }

    private companion object {
        const val ACCURACY = 20_000

        /** How large it counts where the smallest goes first. As in KiCad a track is no larger for being long, and a via is its hole. */
        val PlacedItem.size: Double
            get() = when (val it = item) {
                is Track -> it.width.toDouble() * it.width
                is Via -> (it.stack.drill?.size ?: it.stack.main.size).x.toDouble().let { hole -> hole * hole / 4 }
                else -> box.width.toDouble() * box.height
            }
        val NOTES = LayerSet.of(listOf(Layer.COMMENTS, Layer.DRAWINGS, Layer.ECO_1, Layer.ECO_2))

        /** Whether the part is found all around this piece of it, too. */
        val PlacedItem.isOfBody: Boolean
            get() = key.part != ItemKey.Part.FIELD && item !is BoardText && !layers.intersects(NOTES)
    }
}
