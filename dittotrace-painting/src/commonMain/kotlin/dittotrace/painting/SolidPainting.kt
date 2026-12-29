package dittotrace.painting

import dittotrace.board.BoardShape
import dittotrace.board.ExtrudedModel
import dittotrace.board.FileModel
import dittotrace.board.Footprint
import dittotrace.board.Pad
import dittotrace.board.StackLayer
import dittotrace.board.view.BoardOutline
import dittotrace.board.view.BoardView
import dittotrace.board.view.DrawnItem
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PadItem
import dittotrace.board.view.PlacedItem
import dittotrace.board.view.ViaItem
import dittotrace.board.view.outlinesOf
import dittotrace.drawing.Color
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.PolygonSet
import dittotrace.geometry.intersect
import dittotrace.geometry.simplify
import dittotrace.geometry.subtract
import dittotrace.model.Layer
import dittotrace.model.flipped

/** A part in space: the footprint with the handle [handle], whose body is the [mesh] and reaches [height] millimetres off the board. */
class SolidPart(val handle: Int, val mesh: SolidMesh, val height: Double, val isHeightKnown: Boolean, val low: Corner, val high: Corner) {
    /** A corner of the upright box around it. */
    class Corner(val x: Double, val y: Double, val z: Double)
}

/** A board as it will be when it is made, seen from any side: its body with mask, pads and print, and its [parts]. */
class SolidPainting(private val view: BoardView) {
    private val middle = view.box.let { if (it.width < 0) null else it.center }
    private val fromX = (middle?.x ?: 0) / FlatEye.BOARD_UNITS
    private val fromY = (middle?.y ?: 0) / FlatEye.BOARD_UNITS

    /** How thick the board is, how wide and how high, in millimetres. */
    val thickness: Double = view.board.setup.thickness.takeIf { it > 0 }?.let { it / FlatEye.BOARD_UNITS } ?: USUAL_THICKNESS
    private val outline: PolygonSet = BoardOutline.of(view.board).area
    val width: Double = outline.box.width.coerceAtLeast(0) / FlatEye.BOARD_UNITS
    val depth: Double = outline.box.height.coerceAtLeast(0) / FlatEye.BOARD_UNITS

    val board: SolidMesh by lazy(::makeBoard)

    val parts: List<SolidPart> by lazy {
        buildList { view.forEach { item -> if (item is FootprintItem) part(item)?.let { add(it) } } }
    }

    private fun makeBoard(): SolidMesh {
        val into = SolidMaker(fromX, fromY)
        into.walls(outline, 0.0, thickness, CORE)
        val holes = PolygonSet()
        view.forEachDrilled(view.box) { item ->
            val hole = item.hole ?: return@forEachDrilled
            val shape = PolygonSet().also { hole.addTo(it, ERROR, ErrorSide.INSIDE) }
            into.walls(shape, 0.0, thickness, if (item.isPlated) GOLD else CORE, isHole = true)
            holes.add(shape)
        }
        holes.simplify()
        val face = outline.copy().also { it.subtract(holes) }
        for (isFront in listOf(true, false)) Side(isFront, face, into).paint()
        return into.toMesh()
    }

    private val PlacedItem.isPlated get() = this is ViaItem || (this is PadItem && item.kind != Pad.Kind.HOLE)

    /** One side of the board, whose sheets lie so little over each other that it can't be seen. */
    private inner class Side(private val isFront: Boolean, private val face: PolygonSet, private val into: SolidMaker) {
        private val open = on(if (isFront) Layer.FRONT_MASK else Layer.BACK_MASK)

        fun paint() {
            val copper = on(if (isFront) Layer.FRONT_COPPER else Layer.BACK_COPPER)
            val mask = if (isFront) Layer.FRONT_MASK else Layer.BACK_MASK
            val print = if (isFront) Layer.FRONT_SILK else Layer.BACK_SILK
            val colour = colourOf(mask) ?: MASK
            sheet(face, 0, colour)
            sheet(copper.copy().also { it.subtract(open) }, 1, lighter(colour))
            sheet(copper.also { it.intersect(open) }, 2, GOLD)
            sheet(on(print).also { it.subtract(open) }, PRINT_SHEET, colourOf(print) ?: PRINT)
        }

        private fun sheet(shape: PolygonSet, number: Int, colour: Rgb) {
            if (number > 0) shape.intersect(face)
            val gap = number * SHEET
            into.cap(shape, if (isFront) thickness + gap else -gap, isFront, colour)
        }
    }

    /** All that is on [layer], as one shape. */
    private fun on(layer: Layer) = PolygonSet().also { all ->
        view.forEach(layer, view.box) { if ((it as? DrawnItem)?.isVisible != false) it.drawTo(all, layer, ERROR) }
        all.simplify()
    }

    /** What the board says of the colour of [layer], or null where it says nothing. */
    private fun colourOf(layer: Layer): Rgb? {
        val board = view.board
        val stack = board.stackup.fittedTo(board.layers.enabled, board.setup.thickness).layers
        val name = stack.find { it.layer == layer && it.hasColor }?.sheets?.firstOrNull()?.color.orEmpty()
        return if (name.startsWith("#")) Color.parse(name)?.toRgb() else NAMED[name]
    }

    /** The body of [part], or null where nothing says how it looks. A part whose height isn't known gets one that suits its size. */
    private fun part(part: FootprintItem): SolidPart? {
        val item = part.item
        val raised = item.models.filterIsInstance<ExtrudedModel>().find { it.isShown }
        val isBare = raised == null && item.models.filterIsInstance<FileModel>().none { it.isShown }
        val shape = part.body(item).takeIf { !isBare || it.isKnownToStand(item) } ?: return null
        if (shape.isEmpty()) return null
        val known = raised?.height ?: item.height
        val height = if (known > 0) known / FlatEye.BOARD_UNITS else usualHeight(shape, item)
        val gap = (raised?.gap ?: 0) / FlatEye.BOARD_UNITS
        val low = if (item.isOnBack) -height else thickness + gap
        val high = if (item.isOnBack) -gap else thickness + height
        val colour = raised?.color?.takeIf { !it.isUnspecified }?.toRgb() ?: usualColour(item)
        val into = SolidMaker(fromX, fromY)
        into.walls(shape, low, high, colour)
        into.cap(shape, high, looksUp = true, colour)
        into.cap(shape, low, looksUp = false, colour)
        val box = shape.box
        fun corner(x: Int, y: Double, z: Int) = SolidPart.Corner(x / FlatEye.BOARD_UNITS - fromX, y, z / FlatEye.BOARD_UNITS - fromY)
        return SolidPart(
            part.key.handle,
            into.toMesh(),
            height,
            known > 0,
            corner(box.left, low, box.top),
            corner(box.right, high, box.bottom),
        )
    }

    /** Whether something without a model is a part all the same, and no logo, test point or hole for a screw. */
    private fun PolygonSet.isKnownToStand(item: Footprint) = isNotEmpty() && Footprint.Attribute.BOARD_ONLY !in item && item.pads.size > 1

    /** What is drawn of the body for assembly, or else the room that the part needs. */
    private fun FootprintItem.body(item: Footprint): PolygonSet {
        val layer = if (item.isOnBack) Layer.FRONT_FABRICATION.flipped() else Layer.FRONT_FABRICATION
        val lines = form.placed.drawings.filterIsInstance<BoardShape>().filter { it.layer == layer }.map { it.graphic }
        val drawn = outlinesOf(lines, ERROR, REACH).area
        // The largest one is the body. The others are its pins, or say where the first pin is.
        val body = drawn.polygons.maxByOrNull { it.outline.area }
        if (body != null) return PolygonSet().also { it.addOutline(body.outline.copy()) }
        return (if (item.isOnBack) form.backCourtyard else form.frontCourtyard).area.copy()
    }

    private fun usualHeight(shape: PolygonSet, item: Footprint): Double {
        val across = minOf(shape.box.width, shape.box.height) / FlatEye.BOARD_UNITS
        return if (item.mounting == Footprint.Mounting.THROUGH_HOLE) {
            (across * TALL).coerceIn(TALL_HEIGHTS)
        } else {
            (across * FLAT).coerceIn(FLAT_HEIGHTS)
        }
    }

    private fun usualColour(item: Footprint): Rgb = when (item.reference.takeWhile { it.isLetter() }) {
        "C" -> CERAMIC
        else -> PLASTIC
    }

    private companion object {
        const val ERROR = 5_000

        /** Ends of lines that are this close are joined. */
        const val REACH = 20_000
        const val USUAL_THICKNESS = 1.6

        /** How far the sheets on a side are apart, in millimetres. */
        const val SHEET = 0.012
        const val PRINT_SHEET = 3
        const val FLAT = 0.45
        const val TALL = 0.6
        val FLAT_HEIGHTS = 0.35..2.0
        val TALL_HEIGHTS = 2.0..10.0
        const val CORE: Rgb = 0x7F6B62
        const val MASK: Rgb = 0x3C3675
        const val GOLD: Rgb = 0xBC9D67
        const val PRINT: Rgb = 0xD6D2CB
        const val PLASTIC: Rgb = 0x222222
        const val CERAMIC: Rgb = 0xC2AF8D
        val NAMED: Map<String, Rgb> = mapOf(
            "Green" to 0x1C5A3A,
            "Red" to 0xA51A1C,
            "Blue" to 0x0F3F96,
            "Purple" to MASK,
            "Black" to 0x17171A,
            "White" to 0xEDEDED,
            "Yellow" to 0xB9A60E,
        )
    }
}

private fun Color.toRgb(): Rgb = rgbOf { shift ->
    val share = when (shift) {
        RED -> red
        GREEN -> green
        else -> blue
    }
    (share * FULL).toInt().coerceIn(0, FULL)
}

/** [colour] as it is over copper, which shines through a mask. */
private fun lighter(colour: Rgb): Rgb = rgbOf { shift -> (colour shr shift and FULL).let { it + (FULL - it) / SHINES } }

/** The colour whose parts are what [part] gives for how far each is shifted. */
private inline fun rgbOf(part: (Int) -> Int): Rgb = (part(RED) shl RED) or (part(GREEN) shl GREEN) or part(0)

private const val FULL = 0xFF
private const val RED = 16
private const val GREEN = 8

/** The share of white, as one in so many, that copper adds to the mask over it. */
private const val SHINES = 10
