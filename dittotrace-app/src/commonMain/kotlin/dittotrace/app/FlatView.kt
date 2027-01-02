package dittotrace.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.ditto3d.renderer.Background
import com.isycat.ditto3d.renderer.Camera
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.OverlayVertices
import com.isycat.ditto3d.renderer.Overlays
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import dittotrace.painting.FlatMesh
import dittotrace.painting.FlatPainting
import dittotrace.geometry.Box as Extent

/** Where something flat is looked at from, which is no part of the design and not undone. */
internal open class FlatSight {
    /** Null until the view has a size to show everything in. */
    var eye: FlatEye? by mutableStateOf(null)

    /** From where a box is seen as a whole, or all that there is for null. The view that shows this gives it. */
    var framing: ((Extent?) -> FlatEye)? = null

    /** Shows all of [box], or all that there is where that is null. A [box] that is a point comes into the middle, as large as it is. */
    fun frame(box: Extent?) {
        if (box != null && box.width == 0L && box.height == 0L) {
            eye = eye?.run { copy(x = box.center.x / units, y = box.center.y / units) }
        } else {
            eye = framing?.invoke(box) ?: return
        }
    }

    /** How far off a thing on a board the pointer still finds it. */
    val reach: Int get() = (REACH * (eye?.run { scale * units } ?: 0.0)).toInt()

    /** How many pixels are one of those that sizes are given in, as the view has it. */
    var density: Float = 1f

    /** How far frames stay off what they are around. */
    val roomAround: Double get() = ROOM * density * (eye?.run { scale * units } ?: 0.0)

    /** Brings [at] into the middle, large enough to see what is there. */
    fun lookAt(at: Point) {
        eye = eye?.run { copy(x = at.x / units, y = at.y / units, scale = minOf(scale, NEAR)) }
    }

    private companion object {
        /** The scale at which one place is looked at, where a board is six times as large as it is. */
        const val NEAR = FlatEye.TRUE_SIZE / 600

        /** The same in pixels. */
        const val REACH = 6
        const val ROOM = 6
    }
}

/** The first look at something, which shows all of it in a view of so many pixels. */
internal typealias FirstLook = (width: Int, height: Int) -> FlatEye

/** What a view draws: a [painting] as those of its [triangles] that are shown, and what changes all the time [under] them. */
internal class FlatPicture(val painting: FlatPainting, val triangles: FlatMesh, val under: FlatMesh? = null)

/** A press of the main button: whether it [adds] to what is chosen, or goes on to the [next] thing under the pointer, or is the second of two quick ones. */
internal class Pressing(val adds: Boolean, val next: Boolean, val isDouble: Boolean = false)

/** What the main button does in a [FlatView]. A drag lifts first, is then carried along, and in the end let go. */
internal interface FlatHand {
    fun press(at: Point, how: Pressing)

    fun hover(at: Point) = Unit

    /** The pointer went off the view. */
    fun leave() = Unit

    /** Whether a drag that begins at [at] is one for this hand. */
    fun lift(at: Point): Boolean = false

    fun carry(to: Point) = Unit

    fun letGo(how: Pressing) = Unit

    /** What lies over each other at [at], for the list of a press that is held still there. The first is what a press chooses. */
    fun under(at: Point): List<Under> = emptyList()

    /** What a right press at [at] opens, or nothing. */
    fun menu(at: Point): List<MenuEntry> = emptyList()
}

/**
 * What of a view of this [size] nothing stands on: neither the panels at the left, nor the bars, nor what is as large as [corner]
 * in the lower corner at the right. Beside that and over it are both given, as a wide thing is seen larger over it. In a wide view
 * it is clear of the panels at the right too, which come as soon as something is chosen or routed.
 */
private fun Density.freeOf(size: IntSize, corner: DpSize): List<IntRect> {
    val left = PANELS.roundToPx()
    if (left >= size.width / LEAST_FREE) return listOf(IntRect(IntOffset.Zero, size))
    val right = if (size.width - left * 2 >= ROOMY.roundToPx()) size.width - left else size.width
    val all = IntRect(left, TOP_BAR.roundToPx(), right, size.height - BOTTOM_BAR.roundToPx())
    // A narrow window has no small view.
    if (corner == DpSize.Zero || size.width < NARROW.roundToPx()) return listOf(all)
    val beside = all.copy(right = minOf(right, size.width - corner.width.roundToPx()))
    val over = all.copy(bottom = size.height - corner.height.roundToPx())
    return listOf(beside, over).filter {
        it.width > size.width / LEAST_FREE && it.height > size.height / LEAST_FREE
    }.ifEmpty { listOf(all) }
}

/** What is seen [first] in this part of a view of that [size]. */
private fun IntRect.look(size: IntSize, first: FirstLook): FlatEye =
    first(width, height).dragged((left + right - size.width) / 2.0, (top + bottom - size.height) / 2.0)

/** A part of the width that is this small is too little to look at something in. */
private const val LEAST_FREE = 3

/** Between the panels at both sides there must be this much for a view to keep clear of the right ones before they are there. */
private val ROOMY = 360.dp
private val TOP_BAR = 52.dp
private val BOTTOM_BAR = 60.dp

/**
 * [picture] seen straight on, moved and zoomed as [FlatLooks] says. The main
 * button is for the [hand], and [over] draws on top of the triangles, where the dots of the [grid] are too. In a large
 * view, what is seen [first] keeps clear of the panels at the left, the bars, and what stands in the [corner]. A soft light is
 * behind it all where it [hasBackground].
 */
@Composable
internal fun FlatView(
    picture: FlatPicture,
    sight: FlatSight,
    modifier: Modifier,
    hand: FlatHand,
    over: DrawScope.(FlatEye) -> Unit = {},
    grid: Grid? = null,
    corner: DpSize = DpSize.Zero,
    hasBackground: Boolean = false,
    first: FirstLook,
) {
    val holder by rememberUpdatedState(hand)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val pointer = remember(sight) { ViewPointer(sight) { holder } }
    Box(
        modifier.onSizeChanged { size = it }.takesFocusBack().pointerInput(sight) { pointer.follows(this) }.pointerInput(sight) {
            handles(sight, { holder }, pointer::hold)
        },
    ) {
        if (size.width == 0 || size.height == 0) return@Box
        val free = with(LocalDensity.current) { freeOf(size, corner) }
        val framing = { box: Extent? ->
            val look: FirstLook = { width, height ->
                val all = first(width, height)
                if (box == null) all else FlatEye.around(box, width, height, all.isFromBack, all.units)
            }
            free.map { it.look(size, look) }.minBy { it.scale }
        }
        val density = LocalDensity.current.density
        SideEffect {
            sight.framing = framing
            sight.density = density
        }
        LaunchedEffect(sight, size, sight.eye == null) {
            if (sight.eye == null) sight.eye = framing(null)
        }
        val eye = sight.eye ?: return@Box
        // The view moves under a pointer that rests, too.
        LaunchedEffect(eye, size) { pointer.hover(size) }
        val least = picture.triangles.leastWidth(eye.scale * size.thinnestLine)
        val corners = remember(picture.triangles, least) { picture.triangles.corners(least) }
        val vertices = remember(corners, picture.under) {
            OverlayVertices(picture.under?.let { it.corners() + corners } ?: corners, version = nextVersion())
        }
        val drawn = remember(eye, size, vertices, hasBackground) {
            Picture(frameOf(eye, size, picture.painting, groundOf(hasBackground)), Overlays(vertices), finer = size.finer)
        }
        RenderedPicture(drawn, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            grid?.let { drawGrid(it, eye) }
            over(eye)
            pointer.held?.lit?.let { drawAround(it.around, eye) }
        }
        MenuAt(sight, size) { at -> sight.pointAt(at, size)?.let(holder::menu).orEmpty() }
        pointer.held?.let { HeldList(it, pointer::close) }
    }
}

/** Where the pointer is over a view, and the list that a press held still there has opened. */
private class ViewPointer(private val sight: FlatSight, private val hand: () -> FlatHand) {
    private var at: Offset? = null
    var held: Held? by mutableStateOf(null)
        private set

    /** Tells the hand what the pointer is over in a view of that [size], but not while the list is open. */
    fun hover(size: IntSize) {
        if (held == null) at?.let { sight.pointAt(it, size) }?.let(hand()::hover)
    }

    /** Opens the list of [things] under [at], or closes it where there are none. */
    fun hold(at: Offset, things: List<Under>) {
        close()
        if (things.isEmpty()) return
        held = Held(at, things)
        hand().leave()
    }

    fun close() {
        held?.light(null)
        held = null
    }

    suspend fun follows(scope: PointerInputScope) = scope.awaitPointerEventScope {
        val looks = FlatLooks(sight, MOVES_AFTER.toPx())
        while (true) {
            val event = awaitPointerEvent()
            looks.follow(event, size)
            val place = event.changes.firstOrNull()?.position ?: continue
            when (event.type) {
                PointerEventType.Move, PointerEventType.Enter -> {
                    at = place
                    hover(size)
                }
                PointerEventType.Exit -> {
                    at = null
                    hand().leave()
                }
            }
        }
    }
}

/** A press here takes the keys away from the field or list that had them, so that they are tools again. It is not used up by that. */
@Composable
internal fun Modifier.takesFocusBack(): Modifier {
    val focus = LocalFocusManager.current
    return pointerInput(focus) {
        awaitPointerEventScope {
            while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) focus.clearFocus()
        }
    }
}

/** Whether [down] is the second of two quick presses, less than [near] from the one [before]. */
private fun PointerInputScope.isSecond(down: PointerInputChange, before: PointerInputChange?, near: Float): Boolean =
    before != null && down.uptimeMillis - before.uptimeMillis <= viewConfiguration.doubleTapTimeoutMillis &&
        (down.position - before.position).getDistance() <= near

/**
 * Tells the [hand] of what the main button or a finger does, and [holds] of what lies under it where it is held still, or of nothing.
 * A press that opened a list chooses nothing itself: that is left to the rows of the list.
 */
internal suspend fun PointerInputScope.handles(sight: FlatSight, hand: () -> FlatHand, holds: (Offset, List<Under>) -> Unit) {
    val lifts = LIFTS_AFTER.toPx()
    var before: PointerInputChange? = null
    awaitEachGesture {
        val down = awaitFirstDown()
        if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        val isDouble = isSecond(down, before, lifts)
        before = down.takeIf { !isDouble }
        val how = currentEvent.keyboardModifiers.run { Pressing(addsToChoice, isAltPressed, isDouble) }
        val drag = Drag(sight, size, hand())
        var isHeld = false
        val isOver = follow(down, {
            val things = sight.pointAt(down.position, size)?.let(hand()::under).orEmpty()
            isHeld = things.isNotEmpty()
            holds(down.position, things)
        }) { event, change ->
            val wasStill = !drag.isUnderWay
            drag.follow(down.position, change.position, lifts, isAlone = event.changes.size == 1)
            if (isHeld && wasStill && drag.isUnderWay) holds(down.position, emptyList())
            !drag.isUnderWay
        }
        if (isHeld) before = null
        if (isOver && (!isHeld || drag.isUnderWay)) drag.end(how)
    }
}

/** What the main button does from where it goes down until it is let go. */
private class Drag(private val sight: FlatSight, private val view: IntSize, private val hand: FlatHand) {
    private enum class Kind { NONE, CARRIES, OTHER }

    private var kind = Kind.NONE
    private var at: Point? = null
    val isUnderWay: Boolean get() = kind != Kind.NONE

    /** The pointer went [from] there [to] here. Where it is not [isAlone], two fingers move the view, and whatever comes now is no press. */
    fun follow(from: Offset, to: Offset, lifts: Float, isAlone: Boolean) {
        if (!isAlone) {
            if (kind == Kind.NONE) kind = Kind.OTHER
            return
        }
        at = sight.pointAt(to, view)
        if (kind == Kind.NONE && (to - from).getDistance() > lifts) {
            kind = if (sight.pointAt(from, view)?.let(hand::lift) == true) Kind.CARRIES else Kind.OTHER
        }
        if (kind == Kind.CARRIES) at?.let(hand::carry)
    }

    fun end(how: Pressing) {
        if (kind == Kind.CARRIES) {
            hand.letGo(how)
        } else if (kind == Kind.NONE) {
            at?.let { hand.press(it, how) }
        }
    }
}

/** How far the pointer goes before anything lifts. */
private val LIFTS_AFTER = 8.dp

private fun FlatSight.pointAt(place: Offset, size: IntSize): Point? = eye?.pointAt(place.x - size.width / 2.0, place.y - size.height / 2.0)

private var versions = 0L

/** Tells the renderer that the triangles are others than before, which it otherwise keeps. */
internal fun nextVersion(): Long = ++versions

/** The column of panels at the left, which the first look keeps clear. */
private val PANELS = 304.dp

/** The most pixels a view has for which each is drawn as four. Larger ones are on screens whose own pixels are fine enough. */
private const val MOST_SMOOTHED = 2_500_000

/** The most pixels of a small view, where the lines of a whole sheet are thinner than one. */
private const val SMALL = 300_000

/** How many pixels wide and high each pixel of a view of this size is drawn. */
private val IntSize.finer: Int
    get() = when (width * height) {
        in 0..SMALL -> 4
        in SMALL..MOST_SMOOTHED -> 2
        else -> 1
    }

/** How many pixels wide a line has to be at least: a little over what is needed for no gaps, so that much on little room stays light. */
private val IntSize.thinnestLine: Double get() = minOf(1.0, 1.5 / finer)

/** The renderer draws hard edges. Drawn twice as large and shown at half the size, they are smooth. */
private fun frameOf(eye: FlatEye, size: IntSize, painting: FlatPainting, ground: Background): Frame {
    val finer = size.finer
    val camera = Camera(
        viewProjection = eye.projection(size.width, size.height, painting.fromX, painting.fromY),
        position = floatArrayOf(0f, 0f, 1f),
        viewDirection = floatArrayOf(0f, 0f, 1f),
        right = floatArrayOf(1f, 0f, 0f),
        up = floatArrayOf(0f, 1f, 0f),
        distance = 1f,
        orthographic = true,
    )
    return Frame(size.width * finer, size.height * finer, camera, ground)
}

/** The view gets darker towards its top, so that what stands there can be read on any copper. It never takes a press. */
@Composable
internal fun Shade(modifier: Modifier) {
    val ground = VIEW.surface
    Box(
        modifier.fillMaxWidth().height(240.dp).drawBehind {
            val middle = Offset(size.width * 0.48f, 0f)
            val across = size.width * 0.34f
            val round = Brush.radialGradient(
                0f to ground.copy(alpha = 0.88f),
                0.38f to ground.copy(alpha = 0.74f),
                0.72f to ground.copy(alpha = 0.30f),
                1f to ground.copy(alpha = 0f),
                center = middle,
                radius = size.height,
            )
            scale(across / size.height, 1f, middle) {
                drawRect(round, Offset(middle.x - size.height, 0f), Size(size.height * 2, size.height))
            }
            val end = size.height * 0.62f
            drawRect(
                Brush.verticalGradient(listOf(ground.copy(alpha = 0.62f), ground.copy(alpha = 0f)), 0f, end),
                size = Size(size.width, end),
            )
        },
    )
}

/** The [menu] of a place where the right button goes down and up without a drag, which moves the view instead: that of [sight], so large. */
@Composable
internal fun MenuAt(sight: Any, size: IntSize, menu: (Offset) -> List<MenuEntry>) {
    val asked by rememberUpdatedState(menu)
    var open by remember { mutableStateOf<Pair<IntOffset, List<MenuEntry>>?>(null) }
    Box(
        Modifier.fillMaxSize().pointerInput(sight, size) {
            awaitPointerEventScope {
                var from: Offset? = null
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val at = event.changes.firstOrNull()?.position
                    if (event.type == PointerEventType.Press) {
                        from = at.takeIf { event.buttons.isSecondaryPressed && !event.buttons.isPrimaryPressed }
                    } else if (event.type == PointerEventType.Release) {
                        val still = from?.let { start -> at?.takeIf { (it - start).getDistance() <= MOVES_AFTER.toPx() } }
                        from = null
                        val entries = still?.let(asked).orEmpty()
                        if (still != null && entries.isNotEmpty()) open = still.round() to entries
                    }
                }
            }
        },
    ) {
        val (at, entries) = open ?: return@Box
        Box(Modifier.offset { at }) { Menu({ open = null }) { entries } }
    }
}
