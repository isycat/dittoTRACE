package dittotrace.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DittoColors
import com.isycat.compose.ditto.Elevation
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.OnModelField
import com.isycat.compose.ditto.outerShadow
import dittotrace.app.sketch.SketchMark
import dittotrace.app.sketch.SketchMarks
import dittotrace.app.sketch.SketchSize
import dittotrace.app.sketch.SketchSizeActions
import dittotrace.app.sketch.SketchSizes
import dittotrace.app.sketch.SketchSnap
import dittotrace.app.sketch.SketchState
import dittotrace.app.sketch.sketchAxis
import dittotrace.app.sketch.sketchCurve
import dittotrace.app.sketch.sketchPoint
import dittotrace.app.sketch.sketchPreview
import dittotrace.app.sketch.sketchSnap
import dittotrace.app.sketch.sketchWay
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Dimension
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye

/** Where places of a board are in the pixels of a view whose middle is [centre], as [eye] sees them. */
internal class OnView(private val eye: FlatEye, private val centre: Offset) {
    fun at(point: Point): Offset = eye.placeOf(point).let { (x, y) -> centre + Offset(x.toFloat(), y.toFloat()) }

    /** The [direction] on the board as it goes on the view, one long. */
    fun way(direction: Pair<Double, Double>): Offset =
        Offset(direction.first.toFloat() * if (eye.isFromBack) -1 else 1, direction.second.toFloat()).let { it / it.getDistance() }
}

/** What the pointer is on and what is picked of an open sketch, with all that the constraints among them hold. */
private class Lit(private val curves: Set<Uuid>, private val points: Set<Constraint.Member>, private val held: Set<Constraint.Member>) {
    fun has(curve: Uuid) = curve in curves || held.any { it.id == curve && it.anchor == Constraint.Anchor.WHOLE }

    fun has(point: ScenePoint) = point.members.any { it in points || it in held }

    /** Whether it is about that point itself or the curve of it, so that its ways are shown. */
    fun shows(point: ScenePoint) = point.members.any { it in points || it.id in curves }
}

/** The open sketch of [sketcher] on the view of [eye], and what is drawn into it now, as dittoCAD shows its sketches. */
@Composable
internal fun BoxScope.SketchOnView(sketcher: Sketcher, eye: FlatEye?, chosen: Set<Uuid>) {
    if (eye == null) return
    val open = sketcher.open
    val scene = open.scene
    BoxWithConstraints(Modifier.matchParentSize()) {
        val view = OnView(eye, Offset(constraints.maxWidth / 2f, constraints.maxHeight / 2f))
        val hovered = sketcher.pointed
        val picked = Lit(chosen, emptySet(), open.heldBy(open.tie))
        val pointed = Lit(setOfNotNull(hovered as? Uuid), pointsOf(hovered), open.heldBy(open.pointedTie))
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            if (scene != null) drawScene(scene, view, picked, pointed)
            drawDrawn(sketcher, view)
        }
        if (scene != null) Signs(scene, open, view)
        SizesOnView(sketcher, view)
    }
}

@Suppress("UNCHECKED_CAST")
private fun pointsOf(hovered: Any?): Set<Constraint.Member> = (hovered as? Set<Constraint.Member>).orEmpty()

private fun DrawScope.drawScene(scene: SketchScene, view: OnView, picked: Lit, pointed: Lit) {
    val colors = VIEW
    val origin = scene.board.origin
    sketchAxis(view.at(origin.moved(-AXIS, 0)), view.at(origin.moved(AXIS, 0)), colors)
    sketchAxis(view.at(origin.moved(0, -AXIS)), view.at(origin.moved(0, AXIS)), colors)
    for (curve in scene.curves) {
        sketchCurve(curve.path.map(view::at), colors, curve.state, picked.has(curve.id), pointed.has(curve.id))
    }
    sketchPoint(view.at(origin), colors, SketchState.DEFINED)
    for (point in scene.points) sketchPoint(view.at(point.at), colors, point.state, picked.has(point), pointed.has(point))
    for (point in scene.points) {
        if (picked.shows(point) ||
            pointed.shows(point)
        ) {
            for (way in point.ways) sketchWay(view.at(point.at), view.way(way.x to way.y), colors)
        }
    }
}

private fun Point.moved(across: Int, down: Int) = Point(x + across, y + down)

/** Draws what [sketcher] has in the hand, dashed as it is not there yet, and where it is caught. */
private fun DrawScope.drawDrawn(sketcher: Sketcher, view: OnView) {
    val colors = VIEW
    fun line(points: List<Point>, ghost: Boolean = false) = sketchPreview(points.map(view::at), colors, ghost)
    sketcher.ghost?.let { ghost ->
        line(ghost.path(), ghost = true)
        line(listOf(sketcher.places.first().at, sketcher.next?.at ?: sketcher.places.last().at))
    }
    for (figure in sketcher.figures) line(figure.path())
    val corners = sketcher.corners
    if (corners.size > 1) line(corners)
    if (corners.size > 2) line(listOf(corners.last(), corners.first()), ghost = true)
    sketcher.dimension?.let { drawDimension(it, view, colors) }
    for (place in sketcher.places) sketchPoint(view.at(place.at), colors, SketchState.FREE)
    val next = sketcher.next ?: return
    val on = when (next.by) {
        CaughtBy.END, CaughtBy.CENTRE, CaughtBy.ORIGIN -> SketchSnap.POINT
        CaughtBy.MIDDLE -> SketchSnap.MIDDLE
        CaughtBy.EDGE -> SketchSnap.CURVE
        CaughtBy.NOTHING -> return
    }
    sketchSnap(view.at(next.at), on, colors)
}

private fun DrawScope.drawDimension(dimension: Dimension, view: OnView, colors: DittoColors) {
    val off = (dimension.kind as? Dimension.Straight)?.height?.toDouble()
    val ends = listOf(dimension.start, dimension.end)
    val moved = if (off == null) ends else ends.map { it.besides(dimension.start, dimension.end, off) }
    sketchPreview(moved.map(view::at), colors)
    val leads = if (off == null) listOf(dimension.start.halfwayTo(dimension.end) to dimension.text.at) else ends.zip(moved)
    for ((from, to) in leads) sketchPreview(listOf(view.at(from), view.at(to)), colors, ghost = true)
}

/** The signs of the constraints of [scene]. */
@Composable
private fun Signs(scene: SketchScene, open: OpenSketch, view: OnView) = SketchMarks(
    scene.marks.map { mark ->
        val id = mark.tie.id
        SketchMark(id, mark.kind, view.at(mark.at), mark.tie.kind.words, id == open.tie, id == open.pointedTie, mark.isConflict)
    },
    onHover = { key, isOn ->
        if (isOn) {
            open.pointedTie = key as Uuid
        } else if (open.pointedTie == key) {
            open.pointedTie = null
        }
    },
    onPress = { key, _ -> open.tie = key as Uuid },
)

/** The sizes of the open sketch and of what is drawn now. A digit types the first of these, Tab goes on, Enter places. */
@Composable
private fun SizesOnView(sketcher: Sketcher, view: OnView) {
    val open = sketcher.open
    val home = remember { FocusRequester() }
    val typing = remember(sketcher.step) { SizeTyping(sketcher) }
    val asked = sketcher.measure.askedNow
    val drawn = sketcher.sizes.withIndex().filter { (index, size) -> !size.isAngle || typing.has(index) }
    val there = open.sizes + listOfNotNull(asked?.let(::askedSize))
    if (sketcher.kind != null) {
        Box(Modifier.size(1.dp).focusRequester(home).onKeyEvent(typing::keyed).focusable())
        LaunchedEffect(sketcher.step, drawn.isEmpty()) { if (drawn.isNotEmpty()) home.requestFocus() }
    }
    val active = typing.active
    val opened = asked?.let { SizeKey(it.id, null) } ?: open.asked
    SketchSizes(
        there.map { it.on(view) } + drawn.map { it.value.on(view) },
        SketchSizeActions(onOpen = { open.asked = it as SizeKey }).takeIf { sketcher.kind == null },
        open = opened,
        typed = drawn.indexOfFirst { it.index == active }.takeIf { it >= 0 }?.plus(there.size),
        unplaced = { open.asked = null },
    ) {
        val size = there.find { it.key == opened }
        if (active != null) {
            DrawnField(typing, active, home)
        } else if (size != null) {
            key(opened) {
                AskedField(size, { open.asked = null }) { value ->
                    if (asked == null) open.answer(checkNotNull(size.key), value) else sketcher.measure.answer(value)
                }
            }
        }
    }
}

/** The length of a dimension on the board that is asked for. */
private fun askedSize(asked: Dimension): SceneSize {
    val key = SizeKey(asked.id, null)
    val long = asked.start.distance(asked.end) / FlatEye.BOARD_UNITS
    return SceneSize(key, long, "Length") { SketchSize.Span(it.at(asked.start), it.at(asked.end), null, lengthWords(long), key) }
}

/** The field for a size that is there. */
@Composable
private fun AskedField(size: SceneSize, onLeave: () -> Unit, onSet: (Double) -> Unit) = OnModelField(
    size.value,
    onSet,
    size.word,
    Modifier.onPreviewKeyEvent { it.isEscape.also { isEscape -> if (isEscape) onLeave() } },
    if (size.isAngle) Measure.Degrees else Measure.Millimetres,
    decimals = SIZE_DECIMALS,
    word = size.word,
    width = FIELD_WIDTH,
    focused = true,
)

/** The field for the size [active] of what is drawn now, on the view itself. */
@Composable
private fun DrawnField(typing: SizeTyping, active: Int, home: FocusRequester) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(active) { focus.requestFocus() }
    val shape = RoundedCornerShape(8.dp)
    Field(
        typing.text,
        { text ->
            typing.edit(text)
            if (typing.active == null) home.requestFocus()
        },
        "Size",
        Modifier.width(FIELD_WIDTH).outerShadow(Elevation.Panel, shape).focusRequester(focus).onPreviewKeyEvent { event ->
            typing.commanded(event).also { if (it && typing.active == null) home.requestFocus() }
        },
        error = "This size can't be used".takeIf { typing.isWrong },
        live = true,
        selection = { TextRange(it.length) },
    )
}

private const val SIZE_DECIMALS = 4
private val FIELD_WIDTH = 160.dp

/** How far the axes of a sketch go, 1 m, which is past every board. */
private const val AXIS = 1_000_000_000
