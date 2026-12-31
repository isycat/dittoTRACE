package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ActionBar
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Fact
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.StatusLine
import com.isycat.compose.ditto.ViewEye
import dittotrace.painting.SolidPainting
import kotlin.math.roundToLong

/** The board of [document] in space, over the whole window, with what floats over it. */
@Composable
internal fun SolidScreen(document: DesignDocument, modifier: Modifier) {
    val board = document.board
    BoxWithConstraints(modifier.fillMaxSize().background(Ditto.colors.surface)) {
        if (board == null) return@BoxWithConstraints EmptyState("This design has no board yet", Modifier.align(Alignment.Center))
        ReadBoard(document, board)
        val open =
            document.openBoard?.takeIf { it.board.file == board.file }
                ?: return@BoxWithConstraints LoadingMark(Modifier.align(Alignment.Center))
        val tools = document.tools
        // All tools but Select work on the flat board.
        LaunchedEffect(tools.isFree) { if (!tools.isFree) document.side = DesignDocument.Side.BOARD }
        SolidView(open, document, document.solidSight, Modifier.fillMaxSize())
        Shade(Modifier.align(Alignment.TopCenter))
        val solid = solidOf(open)
        val part = tools.edits.part
        val body = solid?.parts?.find { it.handle in tools.choice.items }
        PanelArea(
            document.solidPanels,
            listOf(PanelSpec(PARTS, "Parts", onRename = null) { PartsPanel(open, document) }) +
                listOfNotNull(part).map { PanelSpec(PLACE, it.reference, onRename = null) { SolidPartPanel(it, body, tools) } },
        )
        SolidCube(
            document.solidSight,
            Modifier.padding(
                end = if (document.small.isOpen &&
                    maxWidth >= NARROW
                ) {
                    document.small.size.width + 16.dp
                } else {
                    0.dp
                },
            ),
        )
        ActionBar(tools.bar(), tools.place, Modifier.fillMaxSize())
        ViewEye(Modifier.align(Alignment.BottomEnd).padding(8.dp)) { viewMenu(document) }
        val facts = listOfNotNull(
            tools.choice.refusal,
            tools.choice.items.takeIf { it.isNotEmpty() }?.let { "${nameOf(document, it)} chosen" },
            solid?.let(::sizeOf),
            "${open.view.board.layers.copperCount} layers",
        )
        StatusLine(listOf(Fact(facts.joinToString(" · "))), emptyList(), Modifier.align(Alignment.BottomStart), onView = true)
    }
}

/** How wide, deep and thick the board is, as `104.5 × 81 × 1.63 mm`. */
private fun sizeOf(solid: SolidPainting): String =
    listOf(solid.width, solid.depth, solid.thickness).joinToString(" × ") { short(it) } + " mm"

private fun short(millimetres: Double): String {
    val hundredths = (millimetres * HUNDRED).roundToLong()
    val rest = (hundredths % HUNDRED).toString().padStart(2, '0').trimEnd('0')
    return "${hundredths / HUNDRED}${if (rest.isEmpty()) "" else ".$rest"}"
}

private const val HUNDRED = 100
