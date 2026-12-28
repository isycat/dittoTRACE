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
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Side
import com.isycat.compose.ditto.StatusLine
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.renderer.Background
import com.isycat.ditto3d.renderer.Camera
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.OverlayVertices
import com.isycat.ditto3d.renderer.Overlays
import dittotrace.board.view.BoardView
import dittotrace.painting.BoardPainting
import dittotrace.painting.FlatEye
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
        if (shown != null) {
            PanelArea(document.boardPanels, listOf(PanelSpec(LAYERS, "Layers", onRename = null) { Layers(shown.board, document.sight) }))
        }
    }
}

/** A board seen straight from the front or the back. */
@Composable
private fun FlatBoard(view: BoardView, sight: BoardSight, modifier: Modifier) {
    val painting = remember(view) { BoardPainting(view) }
    val triangles = remember(painting, sight.showing) { OverlayVertices(painting.triangles(sight.showing), version = nextVersion()) }
    FlatView(painting, triangles, sight, modifier) { width, height ->
        FlatEye.around(view.box, width, height, sight.showing.isFromBack)
    }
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
