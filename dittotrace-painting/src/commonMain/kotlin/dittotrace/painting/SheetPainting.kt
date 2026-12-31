package dittotrace.painting

import dittotrace.drawing.Color
import dittotrace.drawing.DashLengths
import dittotrace.drawing.Fill
import dittotrace.drawing.FontSource
import dittotrace.drawing.Graphic
import dittotrace.drawing.LineStyle
import dittotrace.drawing.TextFormat
import dittotrace.drawing.VerticalAlign
import dittotrace.drawing.addTo
import dittotrace.drawing.dashes
import dittotrace.drawing.hatching
import dittotrace.drawing.textShape
import dittotrace.geometry.Box
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.Point
import dittotrace.geometry.PolygonSet
import dittotrace.geometry.ThickSegment
import dittotrace.schematic.FieldKind
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.Symbol
import dittotrace.schematic.view.Drawn
import dittotrace.schematic.view.Layer
import dittotrace.schematic.view.SheetView
import dittotrace.schematic.view.drawn
import kotlin.math.roundToInt

/** Which of the texts on a sheet are shown. */
data class SheetShowing(
    val hasPinNumbers: Boolean = true,
    val hasNetNames: Boolean = true,
    val hasValues: Boolean = true,
    val hasFootprintNames: Boolean = false,
) {
    internal fun hides(layer: Layer): Boolean = when (layer) {
        Layer.PIN_NUMBER -> !hasPinNumbers
        Layer.LOCAL_LABEL, Layer.GLOBAL_LABEL, Layer.HIERARCHICAL_LABEL -> !hasNetNames
        Layer.VALUE -> !hasValues
        else -> false
    }
}

/**
 * The triangles of a sheet of a schematic. What each item is drawn with is worked out once, and put together with what is chosen. One
 * that follows [before], which shows the same sheet, takes what is as it was from there and has the same middle.
 */
class SheetPainting(private val view: SheetView, private val fonts: FontSource = FontSource.NONE, before: SheetPainting? = null) :
    FlatPainting {
    /** Let go of once what is as it was is taken from there. */
    private var last: SheetPainting? = before

    /** All that is on the sheet. */
    val box: Box by lazy { view.extent }
    override val fromX: Double
    override val fromY: Double

    init {
        val middle = if (before != null || box.width < 0) null else box.center
        fromX = before?.fromX ?: ((middle?.x ?: 0) / FlatEye.SHEET_UNITS)
        fromY = before?.fromY ?: ((middle?.y ?: 0) / FlatEye.SHEET_UNITS)
    }

    private class Piece(
        val item: Int,
        val layer: Layer,
        val corners: FloatArray,
        val colour: Rgb,
        val isGround: Boolean,
        val isFootprintName: Boolean = false,
    )

    /** What each item was drawn with last, by its handle. */
    private val known = HashMap<Int, Pair<SchematicItem, List<Piece>>>()

    private val pieces: List<Piece> by lazy {
        val all = ArrayList<Piece>()
        view.file.items.forEach { handle, item ->
            val drawn = last?.known?.get(handle)?.takeIf { it.first === item }?.second ?: piecesOf(handle)
            known[handle] = item to drawn
            all += drawn
        }
        last = null
        all.sortedBy { it.layer }
    }

    private fun piecesOf(handle: Int): List<Piece> {
        val own = ArrayList<Piece>()
        // Pictures are not triangles, and what is left out of simulations is of no use before there are any.
        val footprint = (view.file.items[handle] as? Symbol)?.field(FieldKind.FOOTPRINT)?.takeIf { it.isVisible }?.text
        for (part in view.drawn(handle)) {
            when {
                part.layer == Layer.NOT_SIMULATED -> Unit
                part is Drawn.Text && part.layer == Layer.FIELD && part.text == footprint ->
                    own +=
                        ArrayList<Piece>().also { it.add(handle, part) }.map {
                            Piece(handle, it.layer, it.corners, it.colour, isGround = false, isFootprintName = true)
                        }
                else -> own.add(handle, part)
            }
        }
        return own
    }

    /** What each part is mounted on, below those that don't say so themselves. */
    private val footprintNames: List<Piece> by lazy {
        val all = ArrayList<Piece>()
        view.file.items.forEach { handle, item ->
            val field = (item as? Symbol)?.field(FieldKind.FOOTPRINT)?.takeIf { !it.isVisible && it.text.isNotEmpty() } ?: return@forEach
            val format = TextFormat(field.content.format.size, vertical = VerticalAlign.TOP)
            val at = view.box(handle).run { Point(center.x, bottom + format.size.y / 2) }
            all.add(handle, Drawn.Text(Layer.FIELD, field.text.substringAfter(':'), at, format))
        }
        all
    }

    /** All triangles, seven numbers a corner for its place and its colour. The items [chosen], by their handles, are lit. */
    fun triangles(chosen: Set<Int> = emptySet(), showing: SheetShowing = SheetShowing()): FloatArray {
        val shown =
            pieces.filter { !showing.hides(it.layer) && (showing.hasFootprintNames || !it.isFootprintName) } +
                if (showing.hasFootprintNames) footprintNames else emptyList()
        val (lit, others) = shown.partition { it.item in chosen && !it.isGround }
        return coloured(others.map { it.corners to it.colour } + lit.map { it.corners to SheetColours.CHOSEN })
    }

    private fun MutableList<Piece>.add(item: Int, part: Drawn) {
        when (part) {
            is Drawn.Shape -> add(item, part)
            is Drawn.Text -> {
                val shape = textShape(part.text, part.at, part.format, fonts)
                add(item, part.layer, colourOf(part, part.format.color)) { shape.addTo(it, ERROR, ErrorSide.INSIDE) }
            }
            is Drawn.Picture -> Unit
        }
    }

    private fun MutableList<Piece>.add(item: Int, part: Drawn.Shape) {
        val graphic = part.graphic
        val fill = graphic.fill
        val line = colourOf(part, graphic.stroke.color)
        val style = view.schematic.settings.style
        when {
            fill.kind.isHatched -> graphic.hatching(style.lineWidth / 2, style.lineWidth * HATCH_STEP, ERROR)?.let { lines ->
                add(item, part.layer, colourOf(part, fill.color)) { it.add(lines.area) }
            }
            fill.kind == Fill.Kind.NONE -> Unit
            else -> {
                val isGround = fill.kind != Fill.Kind.OUTLINE
                val layer = if (fill.kind == Fill.Kind.BACKGROUND) Layer.SYMBOL_BACKGROUND else part.layer
                val inside = if (isGround) colourOf(part, fill.color, layer) else line
                add(item, part.layer, inside, isGround) { graphic.addTo(it, 0, ERROR, ErrorSide.INSIDE) }
            }
        }
        if (graphic.stroke.width >= 0) add(item, part.layer, line) { it.addLines(graphic, DashLengths(style.dash, style.gap)) }
    }

    private fun PolygonSet.addLines(graphic: Graphic, lengths: DashLengths) {
        val stroke = graphic.stroke
        if (stroke.style == LineStyle.SOLID || stroke.style == LineStyle.DEFAULT) {
            graphic.addTo(this, 0, ERROR, ErrorSide.INSIDE, isFilled = false)
        } else {
            graphic.dashes(lengths, ERROR).forEach { ThickSegment(it, stroke.width).addTo(this, ERROR, ErrorSide.INSIDE) }
        }
    }

    private inline fun MutableList<Piece>.add(
        item: Int,
        layer: Layer,
        colour: Rgb,
        isGround: Boolean = false,
        draw: (PolygonSet) -> Unit,
    ) {
        val corners = Corners(this@SheetPainting, FlatEye.SHEET_UNITS).also { it.add(PolygonSet().also(draw)) }.toArray()
        if (corners.isNotEmpty()) add(Piece(item, layer, corners, colour, isGround))
    }

    /** The colour that something has of its own, or else that of its [layer]; closer to the ground for what is not fitted. */
    private fun colourOf(part: Drawn, own: Color, layer: Layer = part.layer): Rgb {
        val full = if (own.isUnspecified) SheetColours[layer] else own.rgb()
        return if (part.isDimmed && layer != Layer.NOT_FITTED) halfWay(full, SheetColours.GROUND) else full
    }

    private companion object {
        /** How far a drawn curve may be off, in the units of the sheet: 10 micrometres. */
        const val ERROR = 100
        const val HATCH_STEP = 20

        const val BYTE = 8
        const val FULL = 0xFF
        val PARTS = listOf(2 * BYTE, BYTE, 0)

        fun Color.rgb(): Rgb = listOf(red, green, blue).fold(0) { all, part -> (all shl BYTE) or (part * FULL).roundToInt() }

        fun halfWay(a: Rgb, b: Rgb): Rgb = PARTS.fold(0) { all, shift ->
            (all shl BYTE) or (((a shr shift and FULL) + (b shr shift and FULL)) / 2)
        }
    }
}
