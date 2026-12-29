package dittotrace.app

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.OnModelField
import com.isycat.compose.ditto.OnModelKeys
import dittotrace.board.BoardShape
import dittotrace.board.Dimension
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The sizes of what [sketcher] draws, each beside what it measures as [eye] sees it. A digit types the first, Tab goes on, Enter places,
 * Escape lets what was typed go.
 */
@Composable
internal fun BoxScope.SketchSizes(sketcher: Sketcher, eye: FlatEye?) {
    val asked = sketcher.measure.askedNow
    if (eye == null || (sketcher.kind == null && asked == null)) return
    val home = remember { FocusRequester() }
    val keys = remember(sketcher.step) { List(MOST_SIZES) { OnModelKeys() } }
    // Digits come here while nothing else has the keyboard, and all other keys go on to the tools.
    Box(Modifier.size(1.dp).focusRequester(home).onKeyEvent { keys.first().keyed(it) }.focusable())
    key(sketcher.step) {
        if (asked != null) AskedLength(sketcher, asked, eye, home) else DrawnSizes(sketcher, eye, home, keys)
    }
}

/** The field for the length of the dimension [asked]. */
@Composable
private fun BoxScope.AskedLength(sketcher: Sketcher, asked: Dimension, eye: FlatEye, home: FocusRequester) = OnModelField(
    asked.length / FlatEye.BOARD_UNITS,
    { sketcher.measure.answer(it) },
    "Length",
    beside(asked.written, asked.start.halfwayTo(asked.end), eye) {}.leaves(sketcher, home),
    Measure.Millimetres,
    decimals = SIZE_DECIMALS,
    focused = true,
)

/** The fields for what is drawn now. */
@Composable
private fun BoxScope.DrawnSizes(sketcher: Sketcher, eye: FlatEye, home: FocusRequester, keys: List<OnModelKeys>) {
    val sizes = sketcher.sizes
    if (sizes.isEmpty()) return
    LaunchedEffect(Unit) { home.requestFocus() }
    sizes.forEachIndexed { index, size ->
        val typed = keys[index]
        OnModelField(
            size.value,
            { sketcher.type(index, it) },
            size.name,
            beside(size.at, size.clearOf, eye) { sketcher.pointer = it }.leaves(sketcher, home).onKeyEvent { typed.keyed(it) },
            if (size.isAngle) Measure.Degrees else Measure.Millimetres,
            onLive = { sketcher.type(index, it) },
            onApply = { sketcher.apply() },
            decimals = if (size.isAngle) 1 else SIZE_DECIMALS,
            keys = typed,
        )
    }
}

/** Escape in a field lets go of what was typed, and gives the keyboard back to the tools. */
private fun Modifier.leaves(sketcher: Sketcher, home: FocusRequester): Modifier = onPreviewKeyEvent { event ->
    val isEscape = event.type == KeyEventType.KeyDown && event.key == Key.Escape
    if (isEscape) {
        home.requestFocus()
        sketcher.untype()
    }
    isEscape
}

/**
 * Where a field for something at [at] stands: past it as seen from [clearOf], so that it covers neither the place nor what leads there.
 * The pointer that comes over it goes on drawing by [hover], and the field moves out of its way.
 */
@Composable
private fun BoxScope.beside(at: Point, clearOf: Point, eye: FlatEye, hover: (Point) -> Unit): Modifier {
    val density = LocalDensity.current
    val place = eye.placeOf(at).let { (x, y) -> Offset(x.toFloat(), y.toFloat()) }
    val away = place - eye.placeOf(clearOf).let { (x, y) -> Offset(x.toFloat(), y.toFloat()) }
    val way = if (away.getDistance() > 0f) away / away.getDistance() else Offset(0f, -1f)
    val centre = with(density) { place + way * (HALF_A_FIELD.toPx() * abs(way.x) + HALF_AS_HIGH.toPx() * abs(way.y) + OFF.toPx()) }
    val over by rememberUpdatedState { on: Offset -> hover((centre + on).let { eye.pointAt(it.x.toDouble(), it.y.toDouble()) }) }
    return Modifier.align(Alignment.Center).offset { IntOffset(centre.x.roundToInt(), centre.y.roundToInt()) }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val isHover = event.type == PointerEventType.Move || event.type == PointerEventType.Enter
                val change = event.changes.first()
                if (isHover && !change.pressed) over(change.position - Offset(size.width / 2f, size.height / 2f))
            }
        }
    }
}

/** Draws what [sketcher] has in the hand, dashed as it is not there yet, and where it is caught. */
internal fun DrawScope.drawSketch(sketcher: Sketcher, eye: FlatEye, accent: Color) {
    val thin = 1.5.dp.toPx()
    val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))
    fun line(points: List<Point>, colour: Color = accent, width: Float = thin, dashed: PathEffect? = null) =
        drawPoints(points.map { at(it, eye) }, PointMode.Polygon, colour, width, StrokeCap.Butt, dashed)
    for (shape in sketcher.puller.pulled.values) {
        line(shape.figure.path(), width = maxOf(thin, (shape.graphic.stroke.width / eye.units / eye.scale).toFloat()))
    }
    sketcher.ghost?.let { ghost ->
        line(ghost.path(), accent.copy(alpha = GHOST))
        line(listOf(sketcher.places.first().at, sketcher.next?.at ?: sketcher.places.last().at), dashed = dashes)
    }
    for (figure in sketcher.figures) line(figure.path(), dashed = dashes)
    val corners = sketcher.corners
    line(corners, dashed = dashes)
    if (corners.size > 2) line(listOf(corners.last(), corners.first()), accent.copy(alpha = GHOST))
    sketcher.dimension?.let { dimension ->
        val middle = dimension.start.halfwayTo(dimension.end)
        val off = (dimension.kind as? Dimension.Straight)?.height?.toDouble()
        val ends = listOf(dimension.start, dimension.end)
        val moved = if (off == null) ends else ends.map { it.besides(dimension.start, dimension.end, off) }
        line(moved)
        if (off !=
            null
        ) {
            ends.zip(moved).forEach { (from, to) -> line(listOf(from, to), width = 1.dp.toPx()) }
        } else {
            line(listOf(middle, dimension.text.at))
        }
    }
    for (place in sketcher.places) drawCircle(accent, 3.dp.toPx(), at(place.at, eye))
    sketcher.next?.let { drawCaught(it, eye, accent) }
}

/** Marks what a place is caught by, as a sketch of dittoCAD does: a ring on a point, a triangle in a middle, a diamond on an edge. */
private fun DrawScope.drawCaught(caught: Caught, eye: FlatEye, accent: Color) {
    val place = at(caught.at, eye)
    val reach = 7.dp.toPx()
    val wide = 1.5.dp.toPx()
    fun strokes(corners: List<Offset>) =
        drawPoints((corners + corners.first()).map { place + it * reach }, PointMode.Polygon, accent, wide, StrokeCap.Round)
    when (caught.by) {
        CaughtBy.END, CaughtBy.CENTRE -> drawCircle(accent, reach, place, style = Stroke(wide))
        CaughtBy.MIDDLE -> strokes(listOf(Offset(-1f, 1f), Offset(0f, -1f), Offset(1f, 1f)))
        CaughtBy.EDGE -> strokes(listOf(Offset(0f, -1f), Offset(1f, 0f), Offset(0f, 1f), Offset(-1f, 0f)))
        CaughtBy.NOTHING -> Unit
    }
}

/** Draws the points that [shape] is pulled by. */
internal fun DrawScope.drawHandles(shape: BoardShape, eye: FlatEye, accent: Color) {
    for (handle in HandlePull.placesOf(shape)) drawCircle(accent, 3.dp.toPx(), at(handle.at, eye))
}

/** How strong what only leads the eye is drawn. */
private const val GHOST = 0.35f

/** Where the length of this stands, which the board writes in the middle of the line. */
private val Dimension.written: Point
    get() = (kind as? Dimension.Straight)?.let { start.halfwayTo(end).besides(start, end, it.height.toDouble()) } ?: text.at

/** How long what this dimension measures is. */
private val Dimension.length: Double get() = start.distance(end)

private val OFF = 24.dp
private val HALF_A_FIELD = 56.dp
private val HALF_AS_HIGH = 16.dp
private const val MOST_SIZES = 2
private const val SIZE_DECIMALS = 3
