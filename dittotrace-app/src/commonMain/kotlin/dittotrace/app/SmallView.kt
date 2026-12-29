package dittotrace.app

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.SecondView
import com.isycat.compose.ditto.SecondViewPlace
import com.isycat.compose.ditto.ViewEye
import dittotrace.app.DesignDocument.Side
import dittotrace.geometry.Point
import dittotrace.model.UuidPath
import kotlin.math.abs

/** The small view over the main one: where it is, and from where it shows each side of the design. */
internal class SmallView {
    /** Where it stands and which side it shows, which is kept from run to run. */
    val place = SecondViewPlace("small", LEAST).also { it.tab = Side.SCHEMATIC.ordinal }
    var isOpen: Boolean by place::shown

    /** How large it is drawn, or nothing while it isn't. */
    var size: DpSize by mutableStateOf(DpSize.Zero)
        private set

    /** Whether it is in its corner, where the panels at the right leave room for it. */
    private var isInCorner: Boolean by mutableStateOf(false)

    /** How much of the view is left to it, from below. */
    val room: Dp get() = if (isInCorner) CORNER + size.height + BETWEEN else 0.dp
    val board = FlatSight()
    val solid = SolidSight()
    private val sheets = HashMap<UuidPath, FlatSight>()

    /** What it takes of the main view of [document] in the corner, which first shows all that there is beside or over it. */
    fun corner(document: DesignDocument): DpSize {
        if (!isOpen || document.board == null) return DpSize.Zero
        val taken = size.takeIf { it.width > 0.dp } ?: USUAL
        return DpSize(taken.width + VIEW_EDGE, taken.height + CORNER)
    }

    fun sheet(path: UuidPath): FlatSight = sheets.getOrPut(path) { FlatSight() }

    /** The sides as they were when the person last changed something here. */
    private var seen: Seen? = null

    /** Which side it shows beside [main]. */
    fun shownBeside(main: Side): Side =
        Side.entries[place.tab].takeIf { it != main } ?: if (main == Side.BOARD) Side.SCHEMATIC else Side.BOARD

    /** What the person did to its heading since the last time, where that calls for another main side than [main]: that one. */
    fun mainAfter(main: Side): Side? {
        val before = seen
        val isSwapped = before != null && before.isExchanged != place.swapped
        val isMainPicked = before != null && before.main == main && before.small != main && place.tab == main.ordinal
        val next = if (before != null && (isSwapped || isMainPicked)) before.small else main
        place.tab = if (next == main) shownBeside(main).ordinal else main.ordinal
        seen = Seen(next, Side.entries[place.tab], place.swapped)
        return next.takeIf { it != main }
    }

    fun stands(size: DpSize, isInCorner: Boolean) {
        this.size = size
        this.isInCorner = isInCorner
    }

    private data class Seen(val main: Side, val small: Side, val isExchanged: Boolean)

    companion object {
        private val LEAST = DpSize(240.dp, 160.dp)
        val USUAL = DpSize(360.dp, 270.dp)

        /** How far it is from the bottom of the view, clear of the text there. */
        val CORNER = 56.dp

        /** How far panels end above it. */
        private val BETWEEN = 10.dp
    }
}

/** How far from the bottom the small view stands beside a long panel, clear of the bar with the tools. */
private val ASIDE_BOTTOM = 80.dp

/** Under this width a window has no second view. */
internal val NARROW = 1100.dp

/** What panels keep clear of: the text below, and at the right the menus and the small view of [document] in its corner. */
internal fun marginsBeside(document: DesignDocument): (Edge) -> PaddingValues = { edge ->
    val free = document.barRoom.below(document.panelsShown.width(edge))
    val below = if (edge == Edge.Right) maxOf(free, document.small.room) else free
    PaddingValues(VIEW_EDGE, if (edge == Edge.Right) document.barRoom.top else VIEW_EDGE, VIEW_EDGE, below)
}

/** The side of [document] that isn't in the main view, small over it. What is chosen there is chosen in both. */
@Composable
internal fun BoxScope.SmallView(document: DesignDocument) {
    val small = document.small
    val panels = document.panelsShown
    val isThere = small.isOpen && document.board != null
    // Panels that are too long for what it leaves take its corner, and it stands beside them.
    SideEffect { panels.eyeRoom = if (isThere) (small.room - BELOW_PANELS).coerceAtLeast(0.dp) else 0.dp }
    if (document.board == null) return
    val main = document.side
    val shown = small.shownBeside(main)
    LaunchedEffect(main, small.place.tab, small.place.swapped) { small.mainAfter(main)?.let { document.side = it } }
    val isAside = panels.eyeBeside
    val end = if (isAside) panels.width(Edge.Right) + VIEW_EDGE * 2 else VIEW_EDGE
    val bottom = if (isAside) ASIDE_BOTTOM else SmallView.CORNER
    if (isThere) DisposableEffect(small) { onDispose { small.stands(DpSize.Zero, isInCorner = false) } }
    val density = LocalDensity.current
    SecondView(
        small.place,
        name = "",
        modifier = Modifier.onGloballyPositioned { at ->
            with(density) {
                val rect = at.boundsInRoot()
                val room = at.findRootCoordinates().size
                val isInCorner = abs(room.width - rect.right - end.toPx()) < 1 && abs(room.height - rect.bottom - bottom.toPx()) < 1
                small.stands(DpSize(at.size.width.toDp(), at.size.height.toDp()), isInCorner)
            }
        },
        size = SmallView.USUAL,
        rests = PaddingValues(VIEW_EDGE, VIEW_EDGE, end, bottom),
        tabs = Side.entries.map { it.words },
    ) {
        CompositionLocalProvider(LocalIsOverPicture provides true) {
            when (shown) {
                Side.SCHEMATIC -> SmallSheet(document)
                Side.BOARD -> SmallBoard(document)
                Side.SOLID -> SmallSolid(document)
            }
        }
    }
}

@Composable
private fun BoxScope.SmallSheet(document: DesignDocument) {
    val open = openSchematic(document)?.value ?: return ViewLoading(Modifier.align(Alignment.Center))
    val place = open.placeShown(document.sheets) ?: return
    ShownSheet(open, place, document, document.small.sheet(place.path), takesTools = false)
}

@Composable
private fun BoxScope.SmallBoard(document: DesignDocument) {
    val board = document.board ?: return
    ReadBoard(document, board)
    val open = document.openBoard?.takeIf { it.board.file == board.file } ?: return ViewLoading(Modifier.align(Alignment.Center))
    val eyes = document.small.board
    val isFromBack = document.sight.showing.isFromBack
    LaunchedEffect(isFromBack) { eyes.eye = eyes.eye?.copy(isFromBack = isFromBack) }
    FlatBoard(open, document, Modifier.fillMaxSize(), eyes) { eye ->
        object : FlatHand {
            override fun press(at: Point, how: Pressing) =
                document.tools.choice.press(at, document.tools.reachWith(eye), how.adds, how.next)
        }
    }
    EyeOnView(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 4.dp)) { viewMenu(document) }
}

@Composable
private fun BoxScope.SmallSolid(document: DesignDocument) {
    val board = document.board ?: return
    ReadBoard(document, board)
    val open = document.openBoard?.takeIf { it.board.file == board.file } ?: return ViewLoading(Modifier.align(Alignment.Center))
    val sight = document.small.solid
    SolidView(open, document, sight, Modifier.fillMaxSize())
    EyeOnView(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 4.dp)) { solidViewMenu(document, sight) }
}
