package dittotrace.app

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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Upright
import com.isycat.compose.ditto.ViewCube
import com.isycat.ditto3d.renderer.Background
import com.isycat.ditto3d.renderer.Frame
import dittotrace.painting.SolidPainting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** From where a board is looked at in space, which is no part of the design and not undone. */
internal class SolidSight {
    /** Null until the view has a size to show everything in. */
    var eye: SolidEye? by mutableStateOf(null)

    /** The board that is seen, or null until it is there. */
    var painting: SolidPainting? by mutableStateOf(null)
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

/** The board of [open] in space, seen by [sight]. A press chooses a part, and drags turn and move the view ([looksAround]). */
@Composable
internal fun SolidView(open: OpenBoard, document: DesignDocument, sight: SolidSight, modifier: Modifier) = Box(modifier) {
    val painting = solidOf(open) ?: return@Box ViewLoading(Modifier.align(Alignment.Center))
    val choice = document.tools.choice
    var size by remember { mutableStateOf(IntSize.Zero) }
    val shown = painting.parts.filter { it.handle !in document.hiddenParts.handles }
    val parts by rememberUpdatedState(shown)
    val hand = remember(document, sight) { SolidHand(document, sight) { parts } }
    Box(
        Modifier.fillMaxSize().onSizeChanged { size = it }.takesFocusBack().pointerInput(sight) {
            looksAround(sight)
        }.pointerInput(sight) {
            hand.presses(this)
        },
    ) {
        if (size.width == 0 || size.height == 0) return@Box
        LaunchedEffect(sight, painting) { sight.painting = painting }
        LaunchedEffect(sight, size) {
            sight.eye = sight.eye?.copy(width = size.width, height = size.height)
                ?: SolidEye.around(painting.width, painting.depth, size.width, size.height)
        }
        // In the new size at once: a frame without the picture would close its renderer and open another.
        val eye = sight.eye?.copy(width = size.width, height = size.height) ?: return@Box
        val ground = VIEW.surface
        val accent = VIEW.primary
        val plain = floatArrayOf(ground.red, ground.green, ground.blue, 1f)
        val line = floatArrayOf(accent.red, accent.green, accent.blue, 1f)
        val solids = remember(painting, shown, choice.items, hand.lit) {
            listOf(Solid(0, painting.board)) +
                shown.map { Solid(it.handle + 1L, it.mesh, it.handle in choice.items || it.handle == hand.lit) }
        }
        RenderedPicture(
            Picture(Frame(size.width, size.height, eye.camera(), Background(plain, plain), outline = line), solids = solids),
            Modifier.fillMaxSize(),
        )
        MenuAt(sight, size) { at ->
            val hit = hand.at(at)
            if (hit != null) document.tools.menus.onPart(hit) else emptyList()
        }
        hand.held?.let { HeldList(it, hand::close) }
    }
}

/** The cube that shows and turns the way [sight] looks. */
@Composable
internal fun BoxScope.SolidCube(sight: SolidSight, keys: SolidKeys, modifier: Modifier) {
    if (sight.eye == null) return
    ViewCube(
        turn = { checkNotNull(sight.eye).turn },
        onTurn = { sight.eye = sight.eye?.copy(turn = it) },
        onDrag = { sight.eye = sight.eye?.turned(it) },
        modifier = modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 48.dp),
        menu = { keys.menu(sight) },
        upright = Upright.YUp,
    )
}
