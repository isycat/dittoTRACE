package dittotrace.painting

import dittotrace.board.FootprintField
import dittotrace.board.ItemKey
import dittotrace.board.view.BoardView
import dittotrace.board.view.DimensionForm
import dittotrace.board.view.DrawnItem
import dittotrace.board.view.PlacedItem
import dittotrace.board.view.TableForm
import dittotrace.board.view.TextBoxForm
import dittotrace.board.view.ZoneItem
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.PolygonSet
import dittotrace.geometry.Segment
import dittotrace.geometry.ThickSegment
import dittotrace.model.Layer

/** What of a board is shown, and how. */
data class Showing(
    val isFromBack: Boolean = false,
    val hidden: Set<Layer> = AT_FIRST,
    val colours: LayerColours = LayerColours(),
    /** Whether the copper of areas is shown. */
    val hasAreas: Boolean = true,
    /** Whether the reference of each part is shown. */
    val hasPartNames: Boolean = true,
    /** Whether the room that each part needs is shown. */
    val hasCourtyards: Boolean = false,
    /** Whether all else is darker while something is chosen. */
    val dims: Boolean = true,
) {
    /** Seen from the other side, where what was shown of the near side's print, mask and paste is shown of that one's. */
    fun turnedOver(): Showing {
        val others = (ON_FRONT zip ON_BACK).flatMap { (front, back) -> listOf(front to back, back to front) }.toMap()
        return copy(isFromBack = !isFromBack, hidden = hidden.mapTo(HashSet()) { others[it] ?: it })
    }

    companion object {
        /** What is not shown until the person asks for it: the print of the far side, and what is only for making the board. */
        val AT_FIRST: Set<Layer> = setOf(Layer.BACK_SILK, Layer.FRONT_MASK, Layer.BACK_MASK, Layer.FRONT_PASTE, Layer.BACK_PASTE)

        /** What lies on the copper of each side, from the copper up. */
        val ON_FRONT: List<Layer> = listOf(Layer.FRONT_MASK, Layer.FRONT_PASTE, Layer.FRONT_SILK)
        val ON_BACK: List<Layer> = listOf(Layer.BACK_MASK, Layer.BACK_PASTE, Layer.BACK_SILK)
    }
}

/**
 * The triangles of a board, layer by layer. Each layer is worked out once, when it is first shown, and what is shown is put together
 * from them. Corners are in millimetres from ([fromX], [fromY]), the middle of the board, where small numbers keep them exact.
 */
class BoardPainting(private val view: BoardView) : FlatPainting {
    private val middle = view.box.let { if (it.width < 0) null else it.center }
    override val fromX: Double = (middle?.x ?: 0) / FlatEye.BOARD_UNITS
    override val fromY: Double = (middle?.y ?: 0) / FlatEye.BOARD_UNITS

    /** The copper layers, the front one first. */
    val copper: List<Layer> = copperLayers(view.board.layers.copperCount)
    private val flats = HashMap<Layer, Flat>()
    private val names = HashMap<Layer, Flat>()
    private val rings by lazy {
        flat(allDrilled()) { item, into ->
            item.hole?.let { ThickSegment(it.segment, it.width + RING).addTo(into, ERROR, ErrorSide.INSIDE) }
        }
    }
    private val holes by lazy { flat(allDrilled()) { item, into -> item.hole?.addTo(into, ERROR, ErrorSide.INSIDE) } }

    /**
     * What [showing] asks for as triangles that lie one over the other: seven numbers a corner, for its place and its colour. The
     * items with the handles in [lit] stand out, footprints with their pads and print. An area does not, because it would hide the board.
     * Those with the handles in [gone] are left out, but for areas.
     */
    fun triangles(showing: Showing, lit: Set<Int> = emptySet(), gone: Set<Int> = emptySet()): FloatArray {
        val (below, above) = showing.order()

        val isDimmed = showing.dims && lit.isNotEmpty()

        fun shown(colour: Rgb) = if (isDimmed) dimmed(colour) else colour

        fun all(layers: List<Layer>) = layers.flatMap { layer ->
            val colour = shown(showing.colours[layer])
            listOfNotNull(
                flat(layer).without(gone, hasAreas = showing.hasAreas) to colour,
                (names(layer).without(gone) to colour).takeIf { showing.hasPartNames },
            )
        }

        fun chosen(layers: List<Layer>) = if (lit.isEmpty()) {
            emptyList()
        } else {
            layers.map { flat(it).only(lit - gone) + names(it).only(lit - gone) to SheetColours.CHOSEN }
        }
        val ring = rings.without(gone) to shown(LayerColours.RING)
        val hole = holes.without(gone) to LayerColours.HOLE
        return coloured(all(below) + ring + chosen(below.filter { it.isCopper }) + hole + all(above) + chosen(above - Layer.EDGE_CUTS))
    }

    /** The layers that are shown, from the far side to the near one: those that holes go through, and those over them. */
    private fun Showing.order(): Pair<List<Layer>, List<Layer>> {
        val stack = if (isFromBack) copper else copper.reversed()
        val (far, near) = with(Showing) { if (isFromBack) ON_FRONT to ON_BACK else ON_BACK to ON_FRONT }
        val room = if (isFromBack) Layer.BACK_COURTYARD else Layer.FRONT_COURTYARD
        val over = near + listOfNotNull(room.takeIf { hasCourtyards }) + Layer.DRAWINGS + Layer.EDGE_CUTS
        return Pair((far.reversed() + stack).filter { it !in hidden }, over.filter { it !in hidden })
    }

    /** The shapes of the items with [handles] on each layer that is shown, but for areas, in the order in which they lie over each other. */
    fun shapes(handles: Set<Int>, showing: Showing): List<Pair<Rgb, PolygonSet>> {
        val items = handles.mapNotNull { view[ItemKey(it)] }.filter { it !is ZoneItem }
        val (below, above) = showing.order()
        fun on(layers: List<Layer>) = layers.map { layer ->
            showing.colours[layer] to PolygonSet().also { set -> items.forEach { if (it.isSeen) it.addTo(set, layer) } }
        }
        val holes = PolygonSet().also { set -> allDrilled(handles).forEach { it.hole?.addTo(set, ERROR, ErrorSide.INSIDE) } }
        return (on(below) + (LayerColours.HOLE to holes) + on(above)).filter { it.second.isNotEmpty() }
    }

    private fun flat(layer: Layer): Flat = flats.getOrPut(layer) {
        val items = ArrayList<PlacedItem>()
        view.forEach(layer, view.box) { if (it.isSeen && !it.isPartName) items += it }
        // Areas lie under the tracks and pads that they flow around.
        flat(items.sortedBy { it !is ZoneItem }) { item, into -> item.addTo(into, layer) }
    }

    /** The references of the parts, which can be shown or not whatever else is on [layer]. */
    private fun names(layer: Layer): Flat = names.getOrPut(layer) {
        val items = ArrayList<PlacedItem>()
        view.forEach(layer, view.box) { if (it.isSeen && it.isPartName) items += it }
        flat(items) { item, into -> item.addTo(into, layer) }
    }

    private val PlacedItem.isPartName: Boolean
        get() = key.part == ItemKey.Part.FIELD && footprint?.fields?.getOrNull(key.index)?.name == FootprintField.REFERENCE

    private val PlacedItem.isSeen: Boolean get() = (this as? DrawnItem)?.isVisible != false

    private fun allDrilled(only: Set<Int>? = null): List<PlacedItem> = buildList {
        view.forEachDrilled(view.box) { if (only == null || it.key.handle in only) add(it) }
    }

    private fun PlacedItem.addTo(into: PolygonSet, layer: Layer) = drawTo(into, layer, ERROR)

    /** The corners of all triangles of [items], two numbers each. */
    private inline fun flat(items: List<PlacedItem>, add: (PlacedItem, PolygonSet) -> Unit): Flat {
        val corners = Corners(this, FlatEye.BOARD_UNITS)
        val ends = IntArray(items.size)
        items.forEachIndexed { number, item ->
            val shape = PolygonSet().also { add(item, it) }
            corners.add(shape)
            ends[number] = corners.size
        }
        return Flat(corners.toArray(), IntArray(items.size) { items[it].key.handle }, ends, areas = items.count { it is ZoneItem })
    }

    private companion object {
        /** How far a drawn curve may be off, in the board's units: 5 micrometres. */
        const val ERROR = 5_000

        /** How much wider than its hole a ring is: 50 micrometres on each side. */
        const val RING = 100_000
    }
}

/** Adds what this shows on [layer]: of a table or a box with text the lines and letters, and not all that is within. */
internal fun PlacedItem.drawTo(into: PolygonSet, layer: Layer, error: Int) {
    when (val form = (this as? DrawnItem)?.form) {
        is TableForm -> {
            for (line in form.lines) {
                ThickSegment(
                    line.segment,
                    line.stroke.width.coerceAtLeast(THINNEST),
                ).addTo(into, error, ErrorSide.INSIDE)
            }
            form.cells.forEach { it.addTextTo(into, 0, error, ErrorSide.INSIDE) }
        }
        is DimensionForm -> {
            form.addTo(into, 0, error, ErrorSide.INSIDE)
            form.text.addTo(into, 0, error, ErrorSide.INSIDE)
        }
        is TextBoxForm -> if (form.source.isKnockout) addTo(into, layer, 0, error, ErrorSide.INSIDE) else form.drawTo(into, error)
        else -> addTo(into, layer, 0, error, ErrorSide.INSIDE)
    }
}

private fun TextBoxForm.drawTo(into: PolygonSet, error: Int) {
    addTextTo(into, 0, error, ErrorSide.INSIDE)
    if (!source.hasBorder) return
    val width = source.border.width.coerceAtLeast(THINNEST)
    corners.indices.forEach {
        ThickSegment(Segment(corners[it], corners[(it + 1) % corners.size]), width).addTo(into, error, ErrorSide.INSIDE)
    }
}

/** A line that has no width is still drawn: a tenth of a millimetre wide. */
private const val THINNEST = 100_000

/** The [corners] of the triangles of items. Those of each end where [ends] says, and it has the handle in [owners]. The first are [areas]. */
private class Flat(private val corners: FloatArray, private val owners: IntArray, private val ends: IntArray, private val areas: Int) {
    fun only(handles: Set<Int>): FloatArray = pick(areas) { it in handles }

    fun without(handles: Set<Int>, hasAreas: Boolean = true): FloatArray = when {
        !hasAreas -> pick(areas) { it !in handles }
        handles.isEmpty() -> corners
        else -> pick(0) { it !in handles }
    }

    private inline fun pick(from: Int, isWanted: (Int) -> Boolean): FloatArray {
        val wanted = (from until owners.size).filter { it < areas || isWanted(owners[it]) }
        val picked = FloatArray(wanted.sumOf { ends[it] - startOf(it) })
        var at = 0
        for (number in wanted) {
            corners.copyInto(picked, at, startOf(number), ends[number])
            at += ends[number] - startOf(number)
        }
        return picked
    }

    private fun startOf(number: Int) = if (number == 0) 0 else ends[number - 1]
}

/** [colour] most of the way to the ground, for what isn't chosen while something else is. */
private fun dimmed(colour: Rgb): Rgb {
    fun part(shift: Int): Int {
        val ground = LayerColours.HOLE shr shift and FULL
        return (ground + ((colour shr shift and FULL) - ground) * DIMMED_TO / HUNDRED) shl shift
    }
    return part(RED) or part(GREEN) or part(0)
}

private const val FULL = 0xFF
private const val RED = 16
private const val GREEN = 8
private const val HUNDRED = 100

/** How many hundredths of a colour are left where it is dimmed. */
private const val DIMMED_TO = 45

/** The copper layers of a board that has [count] of them, the front one first. */
fun copperLayers(count: Int): List<Layer> = listOf(Layer.FRONT_COPPER) + (1..count - 2).map { Layer(2 * it + 2) } + Layer.BACK_COPPER
