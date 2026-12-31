package dittotrace.app

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.SecondView
import com.isycat.compose.ditto.ViewEye
import dittotrace.app.DesignDocument.Side
import dittotrace.geometry.Point
import dittotrace.model.UuidPath

/** The small view over the main one: where it is, and from where it shows each side of the design. */
internal class SmallView {
    var isOpen: Boolean by mutableStateOf(true)

    /** How far it was dragged from its corner at the bottom right. */
    var offset: DpOffset by mutableStateOf(DpOffset.Zero)
        private set
    var size: DpSize by mutableStateOf(DpSize(360.dp, 270.dp))
        private set
    val board = FlatSight()
    val solid = SolidSight()

    /** The side that was asked for last. */
    var side: Side by mutableStateOf(Side.SCHEMATIC)
    private val sheets = HashMap<UuidPath, FlatSight>()

    fun sheet(path: UuidPath): FlatSight = sheets.getOrPut(path) { FlatSight() }

    fun move(by: DpOffset) {
        offset += by
    }

    /** Makes it larger by so much. Its top left corner stays, so that the one at the bottom right follows the pointer. */
    fun grow(by: DpOffset) {
        val new = DpSize((size.width + by.x).coerceAtLeast(LEAST.width), (size.height + by.y).coerceAtLeast(LEAST.height))
        offset += DpOffset(new.width - size.width, new.height - size.height)
        size = new
    }

    private companion object {
        val LEAST = DpSize(240.dp, 160.dp)
    }
}

/** Where the small view stands beside a long panel, clear of the bar with the tools. */
private val ASIDE_END = 322.dp
private val ASIDE_BOTTOM = 80.dp

/** The side of [document] that isn't in the main view, small over it. What is chosen there is chosen in both. */
@Composable
internal fun BoxScope.SmallView(document: DesignDocument) {
    val small = document.small
    if (!small.isOpen || document.board == null) return
    val main = document.side
    val shown = small.side.takeIf { it != main } ?: if (main == Side.BOARD) Side.SCHEMATIC else Side.BOARD

    val isAside = document.tools.job?.isLong == true && small.offset == DpOffset.Zero

    fun swap() {
        small.side = main
        document.side = shown
    }
    SecondView(
        name = "",
        onClose = { small.isOpen = false },
        modifier = Modifier.align(Alignment.BottomEnd)
            .offset(small.offset.x, small.offset.y)
            .padding(end = if (isAside) ASIDE_END else 16.dp, bottom = if (isAside) ASIDE_BOTTOM else 56.dp)
            .size(small.size),
        onSwap = { swap() },
        onDrag = small::move,
        onSize = small::grow,
        tabs = Side.entries.map { it.words },
        shown = shown.ordinal,
        onTab = { if (Side.entries[it] == main) swap() else small.side = Side.entries[it] },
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
    SolidView(open, document, document.small.solid, Modifier.fillMaxSize())
}
