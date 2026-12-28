package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ActionBar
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
import com.isycat.ditto3d.renderer.OverlayVertices
import dittotrace.board.view.BoardView
import dittotrace.painting.FlatEye
import dittotrace.project.ProjectBoard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
        ReadBoard(document, board)
        val open = document.openBoard?.takeIf { it.board.file == board.file }
        if (open == null) LoadingMark(Modifier.align(Alignment.Center)) else FlatBoard(open, document, Modifier.fillMaxSize())
        Shade(Modifier.align(Alignment.TopCenter))
        OverBoard(document, open?.view)
        if (open != null) {
            val panels = listOf(
                PanelSpec(LAYERS, "Layers", onRename = null) { Layers(open.view.board, document.sight) },
                PanelSpec(BOARD_NETS, "Nets", onRename = null) { BoardNets(open) },
            )
            val route = document.tools.route
            val sketch = route?.sketch
            val routing = if (sketch == null) {
                emptyList()
            } else {
                listOf(
                    PanelSpec(ROUTE, open.view.board.nets.name(sketch.net).removePrefix("/"), onRename = null) {
                        RoutePanel(route, sketch)
                    },
                )
            }
            PanelArea(document.boardPanels, panels + routing)
            ActionBar(document.tools.bar(), document.tools.place, Modifier.fillMaxSize())
        }
    }
}

/** Reads the board when the project has another state than the one in the view, as after an undo, and fills its areas where that is due. */
@Composable
private fun ReadBoard(document: DesignDocument, board: ProjectBoard) {
    val project = document.project
    LaunchedEffect(project, board) {
        val read = document.openBoard?.takeIf { it.project === project && it.board.file == board.file }
            ?: withContext(Dispatchers.Default) { OpenBoard.of(project, board) }.also { document.take(it, project) }
        withContext(Dispatchers.Default) { read.filled() }?.let { document.take(it, project) }
    }
    val rules = document.openBoard?.rules ?: return
    LaunchedEffect(rules) { document.tools.route?.sync(rules) }
}

/** A board seen straight from the front or the back, with the track that is being routed. */
@Composable
private fun FlatBoard(open: OpenBoard, document: DesignDocument, modifier: Modifier) {
    val sight = document.sight
    val painting = open.painting
    val lit = document.sheets.lit
    val triangles = remember(painting, sight.showing, lit) {
        val footprints = open.footprintsOf(lit?.onBoard.orEmpty())
        OverlayVertices(painting.triangles(sight.showing, footprints), version = nextVersion())
    }
    val sketch = document.tools.route?.sketch
    FlatView(
        painting,
        triangles,
        sight,
        modifier,
        onPress = document.tools::press,
        onHover = document.tools::hover,
        over = { eye -> sketch?.let { draw(it, open.view, eye, sight.showing) } },
    ) { width, height -> FlatEye.around(open.view.box, width, height, sight.showing.isFromBack) }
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
        listOf(Fact(listOfNotNull(routing(document), document.board?.name, "$layers layers").joinToString(" · "))),
        emptyList(),
        Modifier.align(Alignment.BottomStart),
        onView = true,
    )
}

/** Which net is being routed, or null while none is. */
private fun routing(document: DesignDocument): String? {
    val net = document.tools.route?.sketch?.net ?: return null
    return document.openBoard?.view?.board?.nets?.name(net)?.let { "Routing ${it.removePrefix("/")}" }
}
