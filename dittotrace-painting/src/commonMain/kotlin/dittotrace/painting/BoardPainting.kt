package dittotrace.painting

import dittotrace.board.view.BoardView
import dittotrace.board.view.DrawnItem
import dittotrace.board.view.PlacedItem
import dittotrace.board.view.ZoneItem
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.PolygonSet
import dittotrace.geometry.ThickSegment
import dittotrace.geometry.TriangleMesh
import dittotrace.model.Layer

/** What of a board is shown, and how. */
data class Showing(val isFromBack: Boolean = false, val hidden: Set<Layer> = AT_FIRST, val colours: LayerColours = LayerColours()) {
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
class BoardPainting(private val view: BoardView) {
    private val middle = view.box.let { if (it.width < 0) null else it.center }
    val fromX: Double = (middle?.x ?: 0) / BoardEye.UNITS
    val fromY: Double = (middle?.y ?: 0) / BoardEye.UNITS

    /** The copper layers, the front one first. */
    val copper: List<Layer> = copperLayers(view.board.layers.copperCount)
    private val flats = HashMap<Layer, FloatArray>()
    private val rings by lazy {
        flat(allDrilled()) { item, into ->
            item.hole?.let { ThickSegment(it.segment, it.width + RING).addTo(into, ERROR, ErrorSide.INSIDE) }
        }
    }
    private val holes by lazy { flat(allDrilled()) { item, into -> item.hole?.addTo(into, ERROR, ErrorSide.INSIDE) } }

    /** What [showing] asks for as triangles that lie one over the other: seven numbers a corner, for its place and its colour. */
    fun triangles(showing: Showing): FloatArray {
        val stack = if (showing.isFromBack) copper else copper.reversed()
        val (far, near) = with(Showing) { if (showing.isFromBack) ON_FRONT to ON_BACK else ON_BACK to ON_FRONT }
        val pieces = ArrayList<Pair<FloatArray, Int>>()
        for (layer in far.reversed() + stack) if (layer !in showing.hidden) pieces += flat(layer) to showing.colours[layer]
        pieces += rings to LayerColours.RING
        pieces += holes to LayerColours.HOLE
        for (layer in near + Layer.EDGE_CUTS) if (layer !in showing.hidden) pieces += flat(layer) to showing.colours[layer]
        return coloured(pieces)
    }

    private fun flat(layer: Layer): FloatArray = flats.getOrPut(layer) {
        val items = ArrayList<PlacedItem>()
        view.forEach(layer, view.box) { if ((it as? DrawnItem)?.isVisible != false) items += it }
        // Areas lie under the tracks and pads that they flow around.
        flat(items.sortedBy { it !is ZoneItem }) { item, into -> item.addTo(into, layer) }
    }

    private fun allDrilled(): List<PlacedItem> = buildList { view.forEachDrilled(view.box) { add(it) } }

    private fun PlacedItem.addTo(into: PolygonSet, layer: Layer) = addTo(into, layer, 0, ERROR, ErrorSide.INSIDE)

    /** The corners of all triangles of [items], two numbers each. */
    private inline fun flat(items: List<PlacedItem>, add: (PlacedItem, PolygonSet) -> Unit): FloatArray {
        val corners = Corners()
        for (item in items) {
            val shape = PolygonSet().also { add(item, it) }
            shape.triangles.forEach { corners.add(it) }
        }
        return corners.toArray()
    }

    private fun Corners.add(mesh: TriangleMesh) {
        for (number in 0 until mesh.size * CORNERS) {
            val point = mesh.points[mesh.corner(number / CORNERS, number % CORNERS)]
            add((point.x / BoardEye.UNITS - fromX).toFloat(), (point.y / BoardEye.UNITS - fromY).toFloat())
        }
    }

    private class Corners {
        private var numbers = FloatArray(1024)
        private var count = 0

        fun add(x: Float, y: Float) {
            if (count + 2 > numbers.size) numbers = numbers.copyOf(numbers.size * 2)
            numbers[count++] = x
            numbers[count++] = y
        }

        fun toArray(): FloatArray = numbers.copyOf(count)
    }

    private companion object {
        /** How far a drawn curve may be off, in the board's units: 5 micrometres. */
        const val ERROR = 5_000

        /** How much wider than its hole a ring is: 50 micrometres on each side. */
        const val RING = 100_000
        const val CORNERS = 3
        const val NUMBERS = 7

        fun coloured(pieces: List<Pair<FloatArray, Int>>): FloatArray {
            val all = FloatArray(pieces.sumOf { it.first.size / 2 } * NUMBERS)
            var at = 0
            for ((corners, colour) in pieces) {
                val red = (colour shr 16 and 0xFF) / 255f
                val green = (colour shr 8 and 0xFF) / 255f
                val blue = (colour and 0xFF) / 255f
                for (corner in corners.indices step 2) {
                    all[at++] = corners[corner]
                    all[at++] = corners[corner + 1]
                    all[at++] = 0f
                    all[at++] = red
                    all[at++] = green
                    all[at++] = blue
                    all[at++] = 1f
                }
            }
            return all
        }
    }
}

/** The copper layers of a board that has [count] of them, the front one first. */
fun copperLayers(count: Int): List<Layer> = listOf(Layer.FRONT_COPPER) + (1..count - 2).map { Layer(2 * it + 2) } + Layer.BACK_COPPER
