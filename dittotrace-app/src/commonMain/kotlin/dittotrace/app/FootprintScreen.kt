package dittotrace.app

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ActionBar
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Fact
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.StatusLine
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.renderer.OverlayVertices
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.Footprint
import dittotrace.board.Pad
import dittotrace.footprints.PadGrid
import dittotrace.footprints.padGrids
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt

/** The footprint of the part in [document] with what floats over it. */
@Composable
internal fun BoxScope.FootprintScreen(document: PartDocument) {
    val tools = document.footprintTools
    // Until the libraries are read it is not known what there is to see.
    if (document.design.shelf.libraries != null) FlatFootprint(tools)
    SketchSizes(tools.sketcher, tools.sight.eye)
    EyeOnView(Modifier.align(Alignment.BottomEnd).padding(8.dp)) { tools.menus.view() }
    val measured = tools.measure.length?.let { millimetres(it.roundToInt(), FlatEye.BOARD_UNITS) }
    val grid = "grid ${millimetres(tools.step, FlatEye.BOARD_UNITS)}"
    val facts = listOfNotNull(measured ?: tools.chosenInWords(), grid, tools.sight.eye?.let { "${it.percent}%" })
    ViewStatus(Fact(facts.joinToString(" \u00b7 ")), Modifier.align(Alignment.BottomStart))
    PanelArea(document.footprintPanels, panelsOf(document), margins = marginsOf(document))
    ActionBar(tools.bar(), tools.place, Modifier.fillMaxSize())
}

private fun panelsOf(document: PartDocument): List<PanelSpec> {
    val tools = document.footprintTools
    val left = PanelSpec(PADS, "Pads", onRename = null, actions = {
        IconButton(DittoIcons.Add, "Add a pad", { tools.take(FootprintPen.PAD) }, size = IconSize.Small, bare = true)
    }) { PadList(document) }
    val chosen = when (val one = tools.one) {
        is Pad -> PanelSpec(PAD, one.words, onRename = null, icon = SymbolIcons.Pad) { FootprintPadRows(one, tools) }
        is BoardText -> PanelSpec(PAD, "Text", onRename = null, icon = SymbolIcons.Words) { FootprintTextRows(one, tools) }
        is BoardShape -> PanelSpec(PAD, "Drawing", onRename = null, icon = ToolIcons.Draw) { FootprintShapeRows(one, tools) }
        else -> tools.rows.chosen?.let { grid ->
            PanelSpec(PAD, "${grid.pads.size} pads", onRename = null, icon = SymbolIcons.Pad) { PadRowsRows(grid, tools.rows) }
        } ?: tools.pads.takeIf { it.size > 1 }?.let { pads ->
            PanelSpec(PAD, "${pads.size} pads", onRename = null, icon = SymbolIcons.Pad) { SeveralPadsRows(pads, tools) }
        }
    }
    return listOfNotNull(left, chosen, PanelSpec(FOOTPRINT, "Part", onRename = null) { FootprintRows(document) })
}

private val Pad.words: String get() = if (kind == Pad.Kind.HOLE) "Hole" else "Pad $number"

/** What is chosen in the footprint, in words, or null. */
private fun FootprintTools.chosenInWords(): String? {
    val pad = one as? Pad
    return when {
        pad != null -> pad.words
        chosen.isEmpty() -> null
        else -> if (chosen.size == 1) "1 thing chosen" else "${chosen.size} things chosen"
    }
}

@Composable
private fun FlatFootprint(tools: FootprintTools) {
    val drawing = tools.drawing
    val triangles = remember(drawing, tools.chosen, tools.showing) {
        OverlayVertices(drawing.triangles(tools.chosen, tools.showing), version = nextVersion())
    }
    val shown = tools.shown
    val spans = remember(shown, tools.hasDistances) { if (tools.hasDistances) shown.spans() else emptyList() }
    val accent = VIEW.primary
    val writer = rememberTextMeasurer()
    val words = Ditto.type.body
    FlatView(
        FlatPicture(drawing.painting, triangles),
        tools.sight,
        Modifier.fillMaxSize(),
        hand = tools,
        over = { eye ->
            drawOrigin(eye)
            for (span in spans) drawSpan(span, eye, writer, words)
            (tools.one as? BoardShape)?.takeIf { tools.pen == null && tools.sketcher.pull == null }?.let { drawHandles(it, eye, accent) }
            drawSketch(tools.sketcher, eye, accent)
            tools.frame.ends?.let { (from, to) -> drawFrame(at(from, eye), at(to, eye), accent) }
            tools.measure.line?.let { (from, to) -> drawLine(ON_COPPER, at(from, eye), at(to, eye), 2.dp.toPx(), StrokeCap.Round) }
        },
        grid = Grid(tools.step, tools.document.design.wishes.gridOpacity),
    ) { width, height ->
        val eye = FlatEye.around(shown.drawnBox ?: drawing.box, width, height)
        eye.copy(scale = maxOf(eye.scale, CLOSEST))
    }
}

/** Marks the origin, where the part is taken hold of on a board. */
private fun DrawScope.drawOrigin(eye: FlatEye) {
    val (middle, arm) = at(Point.ZERO, eye) to 6.dp.toPx()
    drawLine(ON_COPPER, middle - Offset(arm, 0f), middle + Offset(arm, 0f), 1.dp.toPx())
    drawLine(ON_COPPER, middle - Offset(0f, arm), middle + Offset(0f, arm), 1.dp.toPx())
}

/** The distance between the places [from] and [to], which is written beside what reaches as far as [edge]. */
private class Span(val from: Point, val to: Point, val edge: Int) {
    val isAcross: Boolean get() = from.y == to.y
}

/** The box around it without its texts, as those can be far longer than the part is. Null where there is nothing else. */
private val Footprint.drawnBox: Box?
    get() = things.filter { it !is BoardText }.mapTo(HashSet()) { it.id }.takeIf { it.isNotEmpty() }?.let(::boxOf)

/** The distances from one column and one row of pads to the next, of the largest group of pads. */
private fun Footprint.spans(): List<Span> {
    val grid = padGrids().filter { it.isFull }.maxByOrNull { it.pads.size } ?: return emptyList()
    val box = drawnBox ?: return emptyList()
    val corner = grid.at(PadGrid.Place(0, 0))
    val across = Span(corner, grid.at(PadGrid.Place(1, 0)), box.end.y).takeIf { grid.columns > 1 }
    val down = Span(corner, grid.at(PadGrid.Place(0, 1)), box.origin.x).takeIf { grid.rows > 1 }
    return listOfNotNull(across, down)
}

private fun DrawScope.drawSpan(span: Span, eye: FlatEye, writer: TextMeasurer, style: TextStyle) {
    // Across they stand below the part, as the reference is above them, and down they stand at the left.
    val off = 28.dp.toPx() * if (span.isAcross) -1 else 1
    val way = if (span.isAcross) Offset(0f, 1f) else Offset(1f, 0f)
    val edge = if (span.isAcross) at(Point(0, span.edge), eye).y else at(Point(span.edge, 0), eye).x
    val ends = listOf(span.from, span.to).map { place ->
        val at = at(place, eye)
        if (span.isAcross) Offset(at.x, edge - off) else Offset(edge - off, at.y)
    }
    val thin = 1.dp.toPx()
    val reach = 6.dp.toPx() * if (span.isAcross) -1 else 1
    for (end in ends) drawLine(QUIET, end - way * reach, end + way * (off - reach), thin)
    drawLine(ON_COPPER, ends[0], ends[1], thin)
    val length = if (span.isAcross) span.to.x - span.from.x else span.to.y - span.from.y
    val text = writer.measure(millimetres(length, FlatEye.BOARD_UNITS), style)
    val middle = (ends[0] + ends[1]) / 2f
    val gap = 6.dp.toPx()
    val corner = if (span.isAcross) {
        Offset(middle.x - text.size.width / 2f, middle.y + gap)
    } else {
        Offset(middle.x - text.size.width - gap * 2, middle.y - text.size.height / 2f)
    }
    drawText(text, ON_COPPER, corner)
}

private val QUIET = Color(0x80D8D6EA)

/** The scale at which a small footprint is seen first, where it is twenty times as large as it is. */
private const val CLOSEST = FlatEye.TRUE_SIZE / 2000
