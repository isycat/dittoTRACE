package dittotrace.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoColors
import com.isycat.compose.ditto.Elevation
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.OnModelField
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.SketchConstraintKind
import com.isycat.compose.ditto.SketchMark
import com.isycat.compose.ditto.SketchMarks
import com.isycat.compose.ditto.SketchSnap
import com.isycat.compose.ditto.SketchState
import com.isycat.compose.ditto.outerShadow
import com.isycat.compose.ditto.sketchAxis
import com.isycat.compose.ditto.sketchBox
import com.isycat.compose.ditto.sketchCurve
import com.isycat.compose.ditto.sketchPoint
import com.isycat.compose.ditto.sketchPreview
import com.isycat.compose.ditto.sketchRegion
import com.isycat.compose.ditto.sketchSnap
import com.isycat.compose.ditto.sketchWay
import dittotrace.app.sketch.SketchSize
import dittotrace.app.sketch.SketchSizeActions
import dittotrace.app.sketch.SketchSizes
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Kind
import dittotrace.board.Dimension
import dittotrace.drawing.Figure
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
private class Lit(picks: List<SketchPick>, private val held: Set<Constraint.Member>) {
    private val curves = picks.filterIsInstance<SketchPick.Curve>().mapTo(HashSet()) { it.id }
    private val points = picks.filterIsInstance<SketchPick.End>().mapTo(HashSet()) { it.member }
    val regions = picks.filterIsInstance<SketchPick.Region>().mapTo(HashSet()) { it.name }
    val hasOrigin = picks.any { it == SketchPick.Origin }

    fun has(curve: Uuid) = curve in curves || held.any { it.id == curve && it.anchor == Constraint.Anchor.WHOLE }

    fun has(point: ScenePoint) = point.members.any { it in points || it in held }

    /** Whether it is about that point itself, so that its ways are shown; those of a curve's ends are not. */
    fun shows(point: ScenePoint) = point.members.any { it in points }
}

/**
 * The open sketch of [sketcher] on the view of [eye], and what is drawn into it now, as dittoCAD shows its sketches. What it asks
 * stands there while that [isAsked].
 */
@Composable
internal fun BoxScope.SketchOnView(sketcher: Sketcher, eye: FlatEye?, panels: PanelPlaces, isAsked: Boolean = true) {
    if (eye == null) return
    val open = sketcher.open
    val scene = open.scene
    var corner by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.matchParentSize().onGloballyPositioned { corner = it.positionInWindow() }) {
        val view = OnView(eye, Offset(constraints.maxWidth / 2f, constraints.maxHeight / 2f))
        val hovered = sketcher.pointed
        val picks = open.picks.all
        val picked = Lit(
            picks,
            scene?.heldBy(picks.filterIsInstance<SketchPick.Tie>().mapTo(HashSet()) { it.id }).orEmpty(),
        )
        val pointed = Lit(
            listOfNotNull(hovered),
            scene?.heldBy(setOfNotNull(open.pointedTie)).orEmpty(),
        )
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            if (scene != null) drawScene(scene, view, picked, pointed, showsAllWays = open.defining.isListed)
            drawDrawn(sketcher, view)
            open.picks.frame?.let { sketchBox(view.at(it.from), view.at(it.to), VIEW, it.isCrossing) }
        }
        if (scene != null) Signs(scene, open, view)
        val room = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        SizesOnView(sketcher, view, panels.covered.map { it.translate(-corner) } + remember(room) { around(room) })
        SketchConflictCard(open, isAsked, Modifier.align(Alignment.TopCenter).padding(top = CONFLICT_TOP).underNotices())
    }
}

private fun DrawScope.drawScene(scene: SketchScene, view: OnView, picked: Lit, pointed: Lit, showsAllWays: Boolean) {
    val colors = VIEW
    val origin = scene.board.origin
    sketchAxis(view.at(origin.moved(-AXIS, 0)), view.at(origin.moved(AXIS, 0)), colors)
    sketchAxis(view.at(origin.moved(0, -AXIS)), view.at(origin.moved(0, AXIS)), colors)
    if (picked.regions.isNotEmpty() || pointed.regions.isNotEmpty()) {
        for (region in scene.regions) {
            val isPicked = region.name in picked.regions
            if (isPicked || region.name in pointed.regions) sketchRegion(region.loops.map { it.map(view::at) }, colors, isPicked)
        }
    }
    for (curve in scene.curves) {
        sketchCurve(curve.path.map(view::at), colors, curve.state, picked.has(curve.id), pointed.has(curve.id), curve.isConstruction)
    }
    sketchPoint(view.at(origin), colors, SketchState.DEFINED, picked.hasOrigin, pointed.hasOrigin)
    for (point in scene.points) sketchPoint(view.at(point.at), colors, point.state, picked.has(point), pointed.has(point))
    for (point in scene.points.filter { showsAllWays || picked.shows(it) || pointed.shows(it) }) {
        for (way in point.ways) sketchWay(view.at(point.at), view.way(way.x to way.y), colors)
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
    if (sketcher.ghost == null && sketcher.figures.isNotEmpty()) line(outline(sketcher.figures))
    val corners = sketcher.corners
    if (corners.size > 1) line(corners)
    if (corners.size > 2) line(listOf(corners.last(), corners.first()), ghost = true)
    sketcher.dimension?.let { drawDimension(it, view, colors) }
    sketcher.trimming?.let { sketchCurve(it.path.map(view::at), colors, SketchState.CONFLICT, hovered = true) }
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

/** The paths of [figures] that go on from each other, as one. */
private fun outline(figures: List<Figure>): List<Point> {
    val left = figures.mapTo(ArrayList()) { it.path() }
    val way = left.removeAt(0).toMutableList()
    while (left.isNotEmpty()) {
        val next = left.minBy { minOf(it.first().distance(way.last()), it.last().distance(way.last())) }
        left -= next
        way += if (next.first().distance(way.last()) <= next.last().distance(way.last())) next else next.reversed()
    }
    return way
}

/** What lies around a view of this [size], where no size may stand. */
private fun around(size: Size): List<Rect> = listOf(
    Rect(-OUTSIDE, -OUTSIDE, 0f, size.height + OUTSIDE),
    Rect(size.width, -OUTSIDE, size.width + OUTSIDE, size.height + OUTSIDE),
    Rect(-OUTSIDE, -OUTSIDE, size.width + OUTSIDE, 0f),
    Rect(-OUTSIDE, size.height, size.width + OUTSIDE, size.height + OUTSIDE),
)

/** The signs of the constraints of [scene]. */
@Composable
private fun Signs(scene: SketchScene, open: OpenSketch, view: OnView) = SketchMarks(
    scene.marks.map { mark ->
        val id = mark.tie.id
        SketchMark(
            id,
            mark.kind,
            view.at(mark.at),
            if (mark.kind ==
                SketchConstraintKind.COINCIDENT
            ) {
                Kind.COINCIDENT.words
            } else {
                mark.tie.kind.words
            },
            SketchPick.Tie(id) in open.picks.all,
            id == open.pointedTie,
            mark.isConflict,
        )
    },
    onHover = { key, isOn ->
        if (isOn) {
            open.pointedTie = key as Uuid
        } else if (open.pointedTie == key) {
            open.pointedTie = null
        }
    },
    onPress = { key, how -> if (open.holding.arming == null) open.picks.pick(SketchPick.Tie(key as Uuid), how.addsToChoice) },
)

/** The sizes of the open sketch and of what is drawn now. A digit types the first of these, Tab goes on, Enter places. */
@Composable
private fun SizesOnView(sketcher: Sketcher, view: OnView, covered: List<Rect>) {
    val open = sketcher.open
    val home = remember { FocusRequester() }
    val typing = remember(sketcher.step, open.made.tie) { SizeTyping(sketcher) }
    val asked = sketcher.measure.askedNow
    val drawn = sketcher.sizes.withIndex().filter { (index, size) -> !size.isAngle || typing.has(index) }
    // The size of what was just made stands as any other until it is typed.
    val isTyped = open.made.tie == null || typing.active != null
    val there =
        open.sizes.filter { !isTyped || it.key?.tie == null || it.key.tie != open.made.tie } + listOfNotNull(asked?.let(::askedSize))
    if (sketcher.kind != null || open.made.tie != null) {
        Box(Modifier.size(1.dp).focusRequester(home).onKeyEvent(typing::keyed).focusable())
        LaunchedEffect(sketcher.step, open.made.tie, drawn.isEmpty()) { if (drawn.isNotEmpty()) home.requestFocus() }
    }
    val active = typing.active
    val opened = asked?.let { SizeKey(it.id, null) } ?: open.asked
    SketchSizes(
        there.map { it.on(view) } + drawn.filter { isTyped }.map { it.value.on(view) },
        SketchSizeActions(onOpen = {
            open.made.settle()
            open.asked = it as SizeKey
        }).takeIf { sketcher.kind == null && open.holding.arming == null },
        covered,
        open = opened,
        typed = drawn.indexOfFirst { it.index == active }.takeIf { it >= 0 }?.plus(there.size),
        unplaced = { open.asked = null },
    ) {
        val size = there.find { it.key == opened }
        if (active != null) {
            DrawnField(typing, active, home)
        } else if (size != null) {
            key(opened) {
                AskedField(size, { open.asked = null }) { value, sum ->
                    if (asked == null) open.answer(checkNotNull(size.key), value, sum) else sketcher.measure.answer(value)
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
private fun AskedField(size: SceneSize, onLeave: () -> Unit, onSet: (Double, String?) -> Unit) {
    val unit = if (size.isAngle) Measure.Degrees else Measure.Millimetres
    // The field says the sum first, and then what that comes to.
    var sum = size.sum
    OnModelField(
        size.value,
        { onSet(it, sum) },
        size.word,
        Modifier.onPreviewKeyEvent { it.isEscape.also { isEscape -> if (isEscape) onLeave() } },
        unit,
        decimals = SIZE_DECIMALS,
        sum = size.sum,
        onSum = { typed -> sum = typed?.let { keptSum(it, unit) } },
        word = size.word,
        width = FIELD_WIDTH,
        focused = true,
    )
}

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
        Modifier.outerShadow(Elevation.Panel, shape).background(Ditto.colors.surfaceLowest, shape)
            .widthIn(min = Ditto.sizes.control).width(IntrinsicSize.Max).focusRequester(focus).onPreviewKeyEvent { event ->
                typing.commanded(event).also { if (it && typing.active == null) home.requestFocus() }
            },
        error = "This size can't be used".takeIf { typing.isWrong },
        live = true,
        selection = { TextRange(it.length) },
    )
}

private const val SIZE_DECIMALS = 4
private val FIELD_WIDTH = 160.dp

private const val OUTSIDE = 10_000f

/** How far the axes of a sketch go, 1 m, which is past every board. */
private const val AXIS = 1_000_000_000
