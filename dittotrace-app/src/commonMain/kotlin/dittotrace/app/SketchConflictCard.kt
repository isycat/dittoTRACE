package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.floating

/**
 * Asks about the constraint that was just put on the sketch of [open], where it can't hold together with others, as dittoCAD does. It has the
 * keyboard as long as it [isAsked], and Enter and Escape give its first and last answer.
 */
@Composable
internal fun SketchConflictCard(open: OpenSketch, isAsked: Boolean, modifier: Modifier) {
    val holding = open.holding
    val against = holding.against ?: return
    val names = open.scene?.let(::SketchNames) ?: return
    if (!isAsked) return
    val keys = remember { FocusRequester() }
    LaunchedEffect(against) { keys.requestFocus() }
    val answers = Modifier.onKeyEvent { event ->
        val isKept = when (event.key) {
            Key.Enter, Key.NumPadEnter -> true
            Key.Escape -> false
            else -> return@onKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) holding.settle(isKept)
        true
    }
    Box(modifier.then(answers).focusRequester(keys).focusTarget().width(CARD_WIDTH).floating(Floating.Panel).padding(bottom = 8.dp)) {
        NoticeBar(
            "This constraint over-constrains the sketch",
            Modifier.fillMaxWidth(),
            tone = Tone.Failed,
            about = "It cannot hold together with: ${against.joinToString("; ", transform = names::numbered)}",
            actions = listOf(
                NoticeAction("Delete those", ButtonKind.Main, onClick = { holding.settle(isKept = true) }),
                NoticeAction("Keep the conflict", ButtonKind.Plain, onClick = holding::accept),
                NoticeAction("Cancel", ButtonKind.Plain, onClick = { holding.settle(isKept = false) }),
            ),
            inPanel = true,
        )
    }
}

private val CARD_WIDTH = 320.dp

/** How far below the top of the view it stands. */
internal val CONFLICT_TOP = 64.dp
