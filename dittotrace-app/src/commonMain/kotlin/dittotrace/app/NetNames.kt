package dittotrace.app

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import dittotrace.board.ItemKey
import dittotrace.board.Pad
import dittotrace.board.TrackSegment
import dittotrace.board.view.BoardView
import dittotrace.board.view.PadItem
import dittotrace.board.view.PlacedItem
import dittotrace.board.view.TrackItem
import dittotrace.board.view.ViaItem
import dittotrace.geometry.Angle
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.rotated
import dittotrace.model.Layer
import dittotrace.painting.FlatEye
import dittotrace.painting.LayerColours
import dittotrace.painting.Showing
import dittotrace.painting.copperLayers
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * The names of the nets on the tracks, pads and vias of the board in [view], and the numbers of the pads, each where it is large enough
 * in the view to be read. They read the right way round from both sides.
 */
internal class NetNames(private val view: BoardView, private val writer: TextMeasurer) {
    private val copper = copperLayers(view.board.layers.copperCount)
    private val texts = HashMap<String, TextLayoutResult>()
    private val covered = HashMap<Pair<ItemKey, Layer>, Boolean>()
    private var coveredBy: List<Layer> = emptyList()
    private var shown = Showing()

    /** Writes them on all that is seen, but not on what is [gone]. */
    fun draw(scope: DrawScope, showing: Showing, eye: FlatEye, gone: Set<Int>) {
        // Names on what is only partly in the view must not go beyond it.
        scope.clipRect { drawAll(showing, eye, gone) }
    }

    private fun DrawScope.drawAll(showing: Showing, eye: FlatEye, gone: Set<Int>) {
        val half = with(size) { Point((width * eye.scale * eye.units / 2).toInt(), (height * eye.scale * eye.units / 2).toInt()) }
        val middle = Point((eye.x * eye.units).toInt(), (eye.y * eye.units).toInt())
        val seen = Box.ofCorners(middle - half, middle + half)
        val nearFirst = (if (showing.isFromBack) copper.reversed() else copper).filter(showing::shows)
        if (nearFirst != coveredBy || showing.hiddenTypes != shown.hiddenTypes || showing.kept != shown.kept) covered.clear()
        coveredBy = nearFirst
        shown = showing
        val pen = Pen(this, eye, ::measured)
        for ((depth, layer) in nearFirst.withIndex().reversed()) {
            val over = nearFirst.subList(0, depth)
            val colour = Color(showing.colourOf(layer) or OPAQUE)
            view.forEach(layer, seen) { item ->
                if (item.key.handle !in gone &&
                    showing.shows(item)
                ) {
                    onLayer(pen, item, layer, colour, over)
                }
            }
        }
        view.forEachDrilled(seen) { item -> if (item.key.handle !in gone && showing.shows(item)) onDrilled(pen, item) }
    }

    private fun onLayer(pen: Pen, item: PlacedItem, layer: Layer, colour: Color, over: List<Layer>) {
        if (item is TrackItem) onTrack(pen, item, colour, over)
        if (item is PadItem && item.hole == null && !item.isCovered(layer, over)) {
            val place = pen.place(item.placed.center(layer), item.placed.size(layer), item.placed.angle)
            pen.write(item.item.number, shortName(item.net), place, Ink(inkOn(colour)))
        }
    }

    private fun onTrack(pen: Pen, item: TrackItem, colour: Color, over: List<Layer>) {
        val track = item.item as? TrackSegment ?: return
        val wide = pen.pixels(track.width)
        if (wide < LEAST_TRACK) return
        val (from, to) = pen.seenPart(track.start, track.end) ?: return
        val middle = pen.eye.pointAt((from.x + to.x) / 2.0 - pen.scope.center.x, (from.y + to.y) / 2.0 - pen.scope.center.y)
        val name = shortName(item.net)
        val high = (wide * TRACK_SHARE).coerceIn(LEAST_ON_TRACK, MOST_HIGH)
        if (name.isEmpty() || pen.width(name, high) + high * 2 > (to - from).getDistance() || isUnder(middle, over)) return
        // A name that is higher than its track lies on a piece of it that is made wider.
        val ground = colour.takeIf { high > wide * TRACK_SHARE }
        pen.write(name, (from + to) / 2f, pen.turnOf(from, to), high, Ink(inkOn(colour), ground))
    }

    /** What is written over a hole has a ground of its own. */
    private fun onDrilled(pen: Pen, item: PlacedItem) {
        if (item is PadItem) {
            if (item.item.kind == Pad.Kind.HOLE) return
            val layer = copper.firstOrNull { it in item.layers } ?: return
            val place = pen.place(item.placed.center(layer), item.placed.size(layer), item.placed.angle)
            pen.write(item.item.number, shortName(item.net), place, OVER_HOLE)
        } else if (item is ViaItem) {
            val wide = pen.pixels(item.box.width.toInt())
            pen.write("", shortName(item.net), Place(pen.on(item.item.at), wide, wide, 0f), OVER_HOLE)
        }
    }

    private fun PadItem.isCovered(layer: Layer, over: List<Layer>): Boolean =
        over.isNotEmpty() && covered.getOrPut(key to layer) { isUnder(placed.center(layer), over) }

    /** Whether copper of a layer [over] it lies on [at]. */
    private fun isUnder(at: Point, over: List<Layer>): Boolean = over.any { layer ->
        var isUnder = false
        view.forEach(layer, Box(at.x, at.y, at.x, at.y)) {
            if (!isUnder &&
                shown.shows(it)
            ) {
                isUnder = it.shape(layer)?.collides(at, 0) == true
            }
        }
        isUnder
    }

    /** The name of [net] without the sheet it is on, and a cross for one that goes nowhere, as in KiCad. */
    private fun shortName(net: Int): String =
        view.board.nets.name(net).let { if (it.startsWith("unconnected-(")) "x" else it.substringAfterLast('/') }

    private fun measured(text: String): TextLayoutResult = texts.getOrPut(text) {
        writer.measure(text, STYLE, softWrap = false, maxLines = 1)
    }

    private fun inkOn(colour: Color): Color = if (colour.luminance() > DARK_BELOW) DARK else LIGHT

    private companion object {
        /** How high texts are measured, from which they are made as large as they are written. */
        val STYLE = TextStyle(fontSize = TextUnit(16f, TextUnitType.Sp), fontWeight = FontWeight.SemiBold)
        val DARK = Color(LayerColours.HOLE or OPAQUE)
        val LIGHT = Color(LayerColours.NAME or OPAQUE)
        val OVER_HOLE = Ink(LIGHT, DARK.copy(alpha = 0.8f))
        const val DARK_BELOW = 0.18f

        /** So many pixels wide a track is at least that has its name on it: with less, names would lie on the tracks beside it. */
        const val LEAST_TRACK = 5f
        const val LEAST_ON_TRACK = 9f

        /** How much of the width of a track its text takes. */
        const val TRACK_SHARE = 0.7f
    }
}

/** The most pixels that a text is high. */
private const val MOST_HIGH = 20f

/** Where a text is written: around [middle] in a field [wide] and [high], turned by [turn] degrees. */
private class Place(val middle: Offset, val wide: Float, val high: Float, val turn: Float)

/** What a [text] is written in, and on what where that is not only what lies there. */
private class Ink(val text: Color, val ground: Color? = null)

/** Writes on the board as [eye] sees it. */
private class Pen(val scope: DrawScope, val eye: FlatEye, private val measured: (String) -> TextLayoutResult) {
    fun pixels(length: Int): Float = (length / eye.units / eye.scale).toFloat()

    fun on(point: Point): Offset = scope.at(point, eye)

    /** How wide [text] is when it is [high]. */
    fun width(text: String, high: Float): Float = measured(text).run { size.width * high / size.height * LINE }

    /** The place on something of this [size], along its longer side. */
    fun place(at: Point, size: Point, angle: Angle): Place {
        val isTall = size.y > size.x
        val along = (if (isTall) Point(0, size.y) else Point(size.x, 0)).rotated(angle)
        val middle = on(at)
        return Place(middle, pixels(maxOf(size.x, size.y)), pixels(minOf(size.x, size.y)), turnOf(middle, on(at + along)))
    }

    /** The degrees that a text is turned by which goes from one of these to the other, so that it doesn't stand on its head. */
    fun turnOf(from: Offset, to: Offset): Float {
        val way = to - from
        val turn = (atan2(way.y, way.x) * HALF_TURN / PI).toFloat()
        return if (turn > QUARTER + SLACK) {
            turn - HALF_TURN
        } else if (turn <= -QUARTER + SLACK) {
            turn + HALF_TURN
        } else {
            turn
        }
    }

    /** The part between [start] and [end] that is in the view. */
    fun seenPart(start: Point, end: Point): Pair<Offset, Offset>? {
        val (from, to) = on(start) to on(end)
        val way = to - from
        var (first, last) = 0f to 1f

        fun within(at: Float, step: Float, most: Float) {
            if (step == 0f) {
                if (at !in 0f..most) last = -1f
                return
            }
            val (one, other) = -at / step to (most - at) / step
            first = maxOf(first, minOf(one, other))
            last = minOf(last, maxOf(one, other))
        }
        within(from.x, way.x, scope.size.width)
        within(from.y, way.y, scope.size.height)
        return if (first < last) from + way * first to from + way * last else null
    }

    /** Writes a [number] with a [name] below it where there is room for both, else both in a line, else the number alone. */
    fun write(number: String, name: String, place: Place, ink: Ink) {
        val whole = listOf(number, name).filter { it.isNotEmpty() }
        if (whole.isEmpty() || place.high < LEAST_HIGH) return
        val nameHigh = fitting(name, place, NAME_SHARE)
        if (whole.size == 2 && nameHigh >= LEAST_HIGH) {
            val numberHigh = fitting(number, place, NUMBER_SHARE)
            val down = Offset(0f, 1f).turned(place.turn)
            write(number, place.middle - down * (nameHigh * APART), place.turn, numberHigh, ink)
            write(name, place.middle + down * (numberHigh * APART), place.turn, nameHigh, ink)
            return
        }
        for (text in listOf(whole.joinToString("  "), number.ifEmpty { name })) {
            val high = fitting(text, place, ALONE_SHARE)
            if (high >= LEAST_HIGH) return write(text, place.middle, place.turn, minOf(high, MOST_ALONE), ink)
        }
    }

    /** How high [text] can be to take that [share] of the height of [place] at most and stay in its width. */
    private fun fitting(text: String, place: Place, share: Float): Float =
        if (text.isEmpty()) 0f else minOf(place.high * share, MOST_HIGH, place.wide * WIDE_SHARE / width(text, 1f))

    /** Writes [text] so [high] around [middle], on the ground of its [ink]. */
    fun write(text: String, middle: Offset, turn: Float, high: Float, ink: Ink) = with(scope) {
        val laid = measured(text)
        val scale = high * LINE / laid.size.height
        val size = Size(laid.size.width.toFloat(), laid.size.height.toFloat())
        withTransform({
            translate(middle.x, middle.y)
            rotate(turn, Offset.Zero)
            scale(scale, scale, Offset.Zero)
        }) {
            val corner = Offset(-size.width / 2, -size.height / 2)
            if (ink.ground != null) {
                val more = size.height * GROUND_MORE
                val field = Size(size.width + 2 * more, size.height * GROUND_HIGH)
                drawRoundRect(ink.ground, Offset(corner.x - more, -field.height / 2), field, CornerRadius(field.height / 2))
            }
            drawText(laid, ink.text, corner)
        }
    }

    private fun Offset.turned(degrees: Float): Offset {
        val angle = degrees * PI / HALF_TURN
        val (sin, cos) = sin(angle).toFloat() to cos(angle).toFloat()
        return Offset(x * cos - y * sin, x * sin + y * cos)
    }

    private companion object {
        const val HALF_TURN = 180
        const val QUARTER = 90

        /** What goes straight up or down always reads upwards, whatever its rounding. */
        const val SLACK = 0.5f

        /** How high a line of text is for letters that are 1 high. */
        const val LINE = 1.25f

        /** The least pixels that a text is high. */
        const val LEAST_HIGH = 6.5f
        const val NUMBER_SHARE = 0.34f
        const val NAME_SHARE = 0.32f
        const val ALONE_SHARE = 0.6f
        const val MOST_ALONE = 14f
        const val WIDE_SHARE = 0.9f

        /** How far the middle of a line is from the middle of both, for each pixel that the other is high. */
        const val APART = 0.6f
        const val GROUND_MORE = 0.3f
        const val GROUND_HIGH = 0.9f
    }
}
