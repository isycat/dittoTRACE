package dittotrace.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.Ray
import com.isycat.compose.ditto.Upright
import com.isycat.compose.ditto.Vec3
import com.isycat.compose.ditto.ViewCube
import com.isycat.ditto3d.renderer.Background
import com.isycat.ditto3d.renderer.Frame
import dittotrace.painting.SolidPainting
import dittotrace.painting.SolidPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow

/** From where a board is looked at in space, which is no part of the design and not undone. */
internal class SolidSight {
    /** Null until the view has a size to show everything in. */
    var eye: SolidEye? by mutableStateOf(null)
}

/** The parts of a board that aren't shown in space, by the handles of their footprints. */
internal class HiddenParts {
    var handles: Set<Int> by mutableStateOf(emptySet())

    fun show(parts: Set<Int>, isShown: Boolean) {
        handles = if (isShown) handles - parts else handles + parts
    }

    /** Hides [all] but [parts], or shows all again where nothing else is shown already. */
    fun isolate(parts: Set<Int>, all: Set<Int>) {
        handles = if (handles == all - parts) emptySet() else all - parts
    }
}

/** The board of [open] in space, or null while that is worked out. The last one stays until the next is there. */
@Composable
internal fun solidOf(open: OpenBoard): SolidPainting? {
    val painting by produceState<SolidPainting?>(null, open) {
        value = withContext(Dispatchers.Default) {
            open.solid.also {
                it.board
                it.parts
            }
        }
    }
    return painting
}

/** The board of [open] in space, seen by [sight]. A press chooses a part, the middle button turns all, and the right one moves it. */
@Composable
internal fun SolidView(open: OpenBoard, document: DesignDocument, sight: SolidSight, modifier: Modifier) = Box(modifier) {
    val painting = solidOf(open) ?: return@Box ViewLoading(Modifier.align(Alignment.Center))
    val choice = document.tools.choice
    var size by remember { mutableStateOf(IntSize.Zero) }
    val shown = painting.parts.filter { it.handle !in document.hiddenParts.handles }
    val parts by rememberUpdatedState(shown)
    Box(
        Modifier.fillMaxSize().onSizeChanged { size = it }.takesFocusBack().pointerInput(sight) {
            awaitPointerEventScope { while (true) sight.follow(awaitPointerEvent()) }
        }.pointerInput(sight) {
            presses { at, adds ->
                val hit = sight.eye?.ray(at)?.let { ray -> parts.hitBy(ray) }?.handle
                choice.choose(if (adds) hit?.let { choice.items.with(it) } ?: choice.items else setOfNotNull(hit))
            }
        },
    ) {
        if (size.width == 0 || size.height == 0) return@Box
        LaunchedEffect(sight, size) {
            sight.eye = sight.eye?.copy(width = size.width, height = size.height)
                ?: SolidEye.around(painting.width, painting.depth, size.width, size.height)
        }
        val eye = sight.eye?.takeIf { it.width == size.width && it.height == size.height } ?: return@Box
        val ground = VIEW.surface
        val accent = VIEW.primary
        val plain = floatArrayOf(ground.red, ground.green, ground.blue, 1f)
        val line = floatArrayOf(accent.red, accent.green, accent.blue, 1f)
        val solids = remember(painting, shown, choice.items) {
            listOf(Solid(0, painting.board)) + shown.map { Solid(it.handle + 1L, it.mesh, it.handle in choice.items) }
        }
        RenderedPicture(
            Picture(Frame(size.width, size.height, eye.camera(), Background(plain, plain), outline = line), solids = solids),
            Modifier.fillMaxSize(),
        )
        MenuAt(sight, size) { at ->
            val hit = sight.eye?.ray(at)?.let { ray -> parts.hitBy(ray) }?.handle
            if (hit != null) document.tools.menus.onPart(hit) else emptyList()
        }
    }
}

private fun Set<Int>.with(handle: Int) = if (handle in this) this - handle else this + handle

/** The cube that shows and turns the way [sight] looks. */
@Composable
internal fun BoxScope.SolidCube(sight: SolidSight, modifier: Modifier) {
    if (sight.eye == null) return
    ViewCube(
        turn = { checkNotNull(sight.eye).turn },
        onTurn = { sight.eye = sight.eye?.copy(turn = it) },
        onDrag = { sight.eye = sight.eye?.turned(it) },
        modifier = modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 48.dp),
        upright = Upright.YUp,
    )
}

/** Hears presses of the main button or a finger that don't become drags, with whether they add to what is chosen. */
private suspend fun PointerInputScope.presses(onPress: (Offset, adds: Boolean) -> Unit) {
    val still = 8.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown()
        if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        val adds = currentEvent.keyboardModifiers.run { isCtrlPressed || isMetaPressed || isShiftPressed }
        var isPress = true
        do {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if ((change.position - down.position).getDistance() > still) isPress = false
        } while (change.pressed)
        if (isPress) onPress(down.position, adds)
    }
}

private fun SolidSight.follow(event: PointerEvent) {
    val change = event.changes.firstOrNull() ?: return
    val eye = eye ?: return
    val buttons = event.buttons
    if (event.type == PointerEventType.Scroll) {
        this.eye = eye.zoomed(CLOSER_PER_STEP.pow(-change.scrollDelta.y.toDouble()), change.position)
        change.consume()
    } else if (event.type == PointerEventType.Move && (buttons.isTertiaryPressed || buttons.isSecondaryPressed)) {
        val way = change.positionChange()
        val turns = buttons.isTertiaryPressed && !event.keyboardModifiers.isShiftPressed
        this.eye = if (turns) eye.turned(way) else eye.moved(way)
        change.consume()
    }
}

private const val CLOSER_PER_STEP = 1.2

/** The first of these parts that [ray] meets. */
internal fun List<SolidPart>.hitBy(ray: Ray): SolidPart? =
    mapNotNull { part -> ray.into(part)?.let { it to part } }.minByOrNull { it.first }?.second

/** How far along this it goes into the box around [part], or null where it goes past. */
private fun Ray.into(part: SolidPart): Double? {
    var first = 0.0
    var last = Double.MAX_VALUE
    for ((axis, range) in listOf(
        Vec3.X to (part.low.x to part.high.x),
        Vec3.Y to (part.low.y to part.high.y),
        Vec3.Z to (part.low.z to part.high.z),
    )) {
        val start = from dot axis
        val speed = way dot axis
        val (one, other) = range
        if (speed == 0.0) {
            if (start < one || start > other) return null
        } else {
            val (near, far) = ((one - start) / speed to (other - start) / speed).let { (a, b) -> minOf(a, b) to maxOf(a, b) }
            first = maxOf(first, near)
            last = minOf(last, far)
        }
    }
    return first.takeIf { it <= last }
}
