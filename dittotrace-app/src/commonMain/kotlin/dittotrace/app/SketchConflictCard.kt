package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.floating

/** Asks about the constraint that was just put on the sketch of [open], where it can't hold together with others, as dittoCAD does. */
@Composable
internal fun SketchConflictCard(open: OpenSketch, modifier: Modifier = Modifier) {
    val holding = open.holding
    val against = holding.against ?: return
    val names = open.scene?.let(::SketchNames) ?: return
    Box(modifier.width(CARD_WIDTH).floating(Floating.Panel).padding(bottom = 8.dp)) {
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

/** How far below the top of the footprint it stands. */
internal val CONFLICT_TOP = 64.dp
