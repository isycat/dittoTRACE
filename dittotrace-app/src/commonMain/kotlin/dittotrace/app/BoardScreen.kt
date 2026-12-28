package dittotrace.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import dittotrace.painting.BoardEye
import dittotrace.painting.BoardPainting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow

/** What stands on the board, as the flip button and the eye: the standard's grey drowns on bright copper. */
private val ON_COPPER = Color(0xFFD8D6EA)

/** The board of [document] over the whole window, with what floats over it. */
@Composable
internal fun BoardScreen(document: DesignDocument, modifier: Modifier) {
    val board = document.board
    Box(modifier.fillMaxSize().background(Ditto.colors.surface)) {
        if (board == null) {
            EmptyState("This design has no board yet", Modifier.align(Alignment.Center))
            return@Box
        }
        val project = document.project
        val view by produceState<BoardView?>(null, project, board) {
            value = withContext(Dispatchers.Default) { project.openBoard(board, ComputerClock).texts.let(::BoardView) }
        }
        val shown = view
        if (shown == null) LoadingMark(Modifier.align(Alignment.Center)) else FlatBoard(shown, document.sight, Modifier.fillMaxSize())
        Shade(Modifier.align(Alignment.TopCenter))
        OverBoard(document, shown)
        shown?.let { LayersPanel(it.board, document.sight, Modifier.align(Alignment.TopStart).padding(16.dp).width(264.dp)) }
    }
}

/** A board seen straight from the front or the back. The wheel comes closer, and the middle or right button drags. */
@Composable
private fun FlatBoard(view: BoardView, sight: BoardSight, modifier: Modifier) {
    val pictures = remember { BoardPictures() }
    DisposableEffect(pictures) { onDispose { pictures.close() } }
    pictures.problem?.let { problem ->
        Box(modifier, Alignment.Center) { EmptyState("The board can’t be drawn on this computer: $problem") }
        return
    }
    val painting = remember(view) { BoardPainting(view) }
    val triangles = remember(painting, sight.showing) { OverlayVertices(painting.triangles(sight.showing), version = nextVersion()) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier.onSizeChanged {
            size = it
            if (sight.eye == null && it.width > 0 && it.height > 0) {
                sight.eye = BoardEye.around(view.box, it.width, it.height, sight.showing.isFromBack)
            }
        }.pointerInput(sight) {
            awaitPointerEventScope { while (true) sight.follow(awaitPointerEvent(), IntSize(this.size.width, this.size.height)) }
        },
    ) {
        val eye = sight.eye
        if (eye == null || size.width == 0 || size.height == 0) return@Box
        val ground = Ditto.colors.surface
        val picture = remember(eye, size, triangles, ground) { pictures.draw(frameOf(eye, size, painting, ground), Overlays(triangles)) }
        picture?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

private var versions = 0L

/** Tells the renderer that the triangles are others than before, which it otherwise keeps. */
private fun nextVersion(): Long = ++versions

private fun BoardSight.follow(event: PointerEvent, size: IntSize) {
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

private fun frameOf(eye: BoardEye, size: IntSize, painting: BoardPainting, ground: Color): Frame {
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
    return Frame(size.width, size.height, camera, Background(plain, plain))
}

/** The view gets darker towards its top, so that what stands there can be read on any copper. It never takes a press. */
@Composable
private fun Shade(modifier: Modifier) {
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

/** The bare buttons and the status text over the board. */
@Composable
private fun BoxScope.OverBoard(document: DesignDocument, view: BoardView?) {
    val sight = document.sight
    val isFromBack = sight.showing.isFromBack
    IconButton(
        TraceIcons.TurnOver,
        sight.turnOver.title,
        sight::seeOtherSide,
        Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 8.dp),
        size = IconSize.Tool,
        keys = sight.turnOver.defaults.map { it.text() },
        tint = if (isFromBack) Ditto.colors.primary else ON_COPPER,
        tipSide = Side.Left,
        bare = true,
    )
    ViewEye(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
        listOf(MenuItem(sight.turnOver.title, TraceIcons.TurnOver, checked = isFromBack, onClick = sight::seeOtherSide))
    }
    val layers = view?.board?.layers?.copperCount ?: return
    StatusLine(
        listOf(Fact(document.board?.name.orEmpty()), Fact("$layers layers")),
        emptyList(),
        Modifier.align(Alignment.BottomStart),
        onView = true,
    )
}
