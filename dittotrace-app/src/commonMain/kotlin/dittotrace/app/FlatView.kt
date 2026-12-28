package dittotrace.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Fact
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Side
import com.isycat.compose.ditto.StatusLine
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.renderer.Background
import com.isycat.ditto3d.renderer.Camera
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.OverlayVertices
import com.isycat.ditto3d.renderer.Overlays
import dittotrace.board.view.BoardView
import dittotrace.geometry.Point
import dittotrace.painting.BoardPainting
import dittotrace.painting.FlatEye
import dittotrace.painting.FlatPainting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow

/** Where something flat is looked at from, which is no part of the design and not undone. */
internal open class FlatSight {
    /** Null until the view has a size to show everything in. */
    var eye: FlatEye? by mutableStateOf(null)
}

/** The first look at something, which shows all of it in a view of so many pixels. */
internal typealias FirstLook = (width: Int, height: Int) -> FlatEye

/**
 * [painting] seen straight on as its [triangles]. The wheel comes closer, and the middle or right button drags. [onPress] hears where
 * the main button was let go without a drag.
 */
@Composable
internal fun FlatView(
    painting: FlatPainting,
    triangles: OverlayVertices,
    sight: FlatSight,
    modifier: Modifier,
    onPress: (Point) -> Unit = {},
    first: FirstLook,
) {
    val pictures = remember { BoardPictures() }
    DisposableEffect(pictures) { onDispose { pictures.close() } }
    pictures.problem?.let { problem ->
        Box(modifier, Alignment.Center) { EmptyState("This can’t be drawn on this computer: $problem") }
        return
    }
    val press by rememberUpdatedState(onPress)
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier.onSizeChanged { size = it }.pointerInput(sight) {
            awaitPointerEventScope { while (true) sight.follow(awaitPointerEvent(), IntSize(this.size.width, this.size.height)) }
        }.pointerInput(sight) {
            detectTapGestures { at ->
                sight.eye?.pointAt(at.x - this.size.width / 2.0, at.y - this.size.height / 2.0)?.let(press)
            }
        },
    ) {
        if (size.width == 0 || size.height == 0) return@Box
        val aside = with(LocalDensity.current) { PANELS.roundToPx() }.takeIf { it < size.width / 3 } ?: 0
        LaunchedEffect(sight, size) {
            if (sight.eye == null) sight.eye = first(size.width - aside, size.height).dragged(aside / 2.0, 0.0)
        }
        val eye = sight.eye ?: return@Box
        val ground = Ditto.colors.surface
        val picture = remember(eye, size, triangles, ground) { pictures.draw(frameOf(eye, size, painting, ground), Overlays(triangles)) }
        picture?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

private var versions = 0L

/** Tells the renderer that the triangles are others than before, which it otherwise keeps. */
internal fun nextVersion(): Long = ++versions

private fun FlatSight.follow(event: PointerEvent, size: IntSize) {
    val change = event.changes.firstOrNull() ?: return
    val eye = eye ?: return
    val buttons = event.buttons
    val drags = buttons.isTertiaryPressed || (buttons.isSecondaryPressed && !buttons.isPrimaryPressed)
    if (event.type == PointerEventType.Scroll) {
        val at = change.position - Offset(size.width / 2f, size.height / 2f)
        this.eye = eye.zoomed(CLOSER_PER_STEP.pow(-change.scrollDelta.y.toDouble()), at.x.toDouble(), at.y.toDouble())
        change.consume()
    } else if (event.type == PointerEventType.Move && drags) {
        val way = change.positionChange()
        this.eye = eye.dragged(way.x.toDouble(), way.y.toDouble())
        change.consume()
    }
}

private const val CLOSER_PER_STEP = 1.2

/** The column of panels at the left, which the first look keeps clear. */
private val PANELS = 304.dp

/** The most pixels a view has for which each is drawn as four. Larger ones are on screens whose own pixels are fine enough. */
private const val MOST_SMOOTHED = 2_500_000

/** The renderer draws hard edges, so that thin lines break up. Drawn twice as large and shown at half the size, they are smooth. */
private fun frameOf(eye: FlatEye, size: IntSize, painting: FlatPainting, ground: Color): Frame {
    val finer = if (size.width * size.height <= MOST_SMOOTHED) 2 else 1
    val plain = floatArrayOf(ground.red, ground.green, ground.blue, 1f)
    val camera = Camera(
        viewProjection = eye.projection(size.width, size.height, painting.fromX, painting.fromY),
        position = floatArrayOf(0f, 0f, 1f),
        viewDirection = floatArrayOf(0f, 0f, 1f),
        right = floatArrayOf(1f, 0f, 0f),
        up = floatArrayOf(0f, 1f, 0f),
        distance = 1f,
        orthographic = true,
    )
    return Frame(size.width * finer, size.height * finer, camera, Background(plain, plain))
}

/** The view gets darker towards its top, so that what stands there can be read on any copper. It never takes a press. */
@Composable
internal fun Shade(modifier: Modifier) {
    val ground = Ditto.colors.surface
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
