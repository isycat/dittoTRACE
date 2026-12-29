package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ActionBar
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.Fact
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.Mode
import com.isycat.compose.ditto.ModeSelector
import com.isycat.compose.ditto.PageButton
import com.isycat.compose.ditto.PanelArea
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.StatusLine
import com.isycat.compose.ditto.ViewEye
import com.isycat.ditto3d.renderer.OverlayVertices
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibraryText
import kotlin.math.hypot
import kotlin.math.roundToInt
import dittotrace.geometry.Box as Extent

/** The part in [document], of which either the symbol or the footprint is over the whole window. */
@Composable
internal fun PartScreen(document: PartDocument, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxSize().background(VIEW.surface)) {
    document.design.shelf.Kept()
    val isSymbol = document.side == PartDocument.Side.SYMBOL
    if (isSymbol) SymbolScreen(document) else FootprintScreen(document)
    Row(
        Modifier.padding(start = (if (isSymbol) document.panels else document.footprintPanels).besideLeft, top = VIEW_EDGE)
            .then(document.barRoom.watched(maxWidth)),
        Arrangement.spacedBy(8.dp),
    ) {
        if (document.hasSymbol) ModeSelector(SIDES, document.side, { document.side = it })
        ViewMenus(if (isSymbol) document.tools.menus.overView() else document.footprintTools.menus.overView())
    }
    PageButton(
        "Save part",
        document::save,
        Modifier.align(Alignment.BottomEnd).padding(end = BESIDE_EYE, bottom = VIEW_EDGE),
        SymbolIcons.Save,
    )
}

private val SIDES = PartDocument.Side.entries.map { Mode(it, it.words) }

/** The symbol of the part in [document] with what floats over it. */
@Composable
private fun BoxScope.SymbolScreen(document: PartDocument) {
    val tools = document.tools
    FlatSymbol(tools)
    EyeOnView(Modifier.align(Alignment.BottomEnd).padding(8.dp)) { tools.menus.view() }
    val facts = listOfNotNull(chosenInWords(document), "grid ${millimetres(tools.step)}", tools.sight.eye?.let { "${it.percent}%" })
    ViewStatus(Fact(facts.joinToString(" \u00b7 ")), Modifier.align(Alignment.BottomStart))
    Panels(document)
    ActionBar(tools.bar(), tools.place, Modifier.fillMaxSize())
}

@Composable
private fun BoxScope.Panels(document: PartDocument) {
    val tools = document.tools
    val one = tools.chosen.singleOrNull()?.let(document.symbol.items::getOrNull)
    val pins = tools.chosen.map { document.symbol.items.getOrNull(it) }
    val left = PanelSpec(PINS, "Pins", onRename = null, actions = {
        IconButton(DittoIcons.Add, "Add a pin", { tools.take(SymbolPen.PIN) }, size = IconSize.Small, bare = true)
    }) { PinList(document) }
    val chosen = when (one) {
        is LibraryPin -> PanelSpec(PIN, "Pin ${one.number}", onRename = null, icon = SymbolIcons.Pin) { PinRows(listOf(one), tools) }
        is LibraryText -> PanelSpec(PIN, "Text", onRename = null, icon = SymbolIcons.Words) { TextRows(one, tools) }
        else -> if (pins.size > 1 && pins.all { it is LibraryPin }) {
            PanelSpec(PIN, "${pins.size} pins", onRename = null, icon = SymbolIcons.Pin) {
                PinRows(pins.filterIsInstance<LibraryPin>(), tools)
            }
        } else {
            null
        }
    }
    val part = PanelSpec(PART, "Part", onRename = null) { PartRows(document) }
    PanelArea(
        document.panels,
        listOfNotNull(left, chosen, part),
        margins = marginsOf(document),
    )
}

/** What the panels of a part editor keep clear of: the menus, where those reach over the right ones, and the button to save. */
internal fun marginsOf(document: PartDocument): (Edge) -> PaddingValues = { edge ->
    PaddingValues(
        VIEW_EDGE,
        if (edge ==
            Edge.Right
        ) {
            document.barRoom.top
        } else {
            VIEW_EDGE
        },
        VIEW_EDGE,
        maxOf(BELOW_SAVE, document.barRoom.below()),
    )
}

/** What is chosen in the symbol, in words, or null. */
private fun chosenInWords(document: PartDocument): String? {
    val chosen = document.tools.chosen
    val one = chosen.singleOrNull()?.let(document.symbol.items::getOrNull)
    return when {
        one is LibraryPin -> "Pin ${one.number}"
        chosen.isEmpty() -> null
        else -> if (chosen.size == 1) "1 thing chosen" else "${chosen.size} things chosen"
    }
}

@Composable
private fun FlatSymbol(tools: SymbolTools) {
    val shown = tools.shown
    val drawing = remember(shown, tools.unit) { SymbolDrawing.of(shown, tools.unit) } ?: return
    val triangles = remember(drawing, tools.chosen) { OverlayVertices(drawing.triangles(tools.chosen), version = nextVersion()) }
    val accent = VIEW.primary
    val quiet = Ditto.quietInk
    FlatView(
        FlatPicture(drawing.painting, triangles),
        tools.sight,
        Modifier.fillMaxSize(),
        hand = tools,
        over = { eye ->
            for (index in shown.itemsIn(tools.unit)) {
                if ((shown.items[index] as? LibraryPin)?.isVisible == false) drawHidden(shown.boxOf(index), eye, quiet)
            }
            drawNew(tools, eye, accent)
            tools.frame.ends?.let { (from, to) -> drawFrame(at(from, eye), at(to, eye), accent) }
        },
        grid = Grid(tools.step, tools.document.design.wishes.gridOpacity),
    ) { width, height ->
        val eye = FlatEye.around(drawing.painting.box, width, height, units = FlatEye.SHEET_UNITS)
        eye.copy(scale = maxOf(eye.scale, NEAREST))
    }
}

/** Marks a pin that is hidden on sheets. */
private fun DrawScope.drawHidden(box: Extent, eye: FlatEye, color: Color) {
    val room = Offset(4.dp.toPx(), 4.dp.toPx())
    val (from, to) = at(box.origin, eye) - room to at(box.end, eye) + room
    val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
    val size = Size(to.x - from.x, to.y - from.y)
    drawRoundRect(color, from, size, CornerRadius(4.dp.toPx()), Stroke(1.dp.toPx(), pathEffect = dashes))
}

/** Draws what a tool is about to put into the symbol. */
private fun DrawScope.drawNew(tools: SymbolTools, eye: FlatEye, accent: Color) {
    val places = tools.drawnWay.map { at(it, eye) }
    val line = Stroke(2.dp.toPx())
    if (places.size < 2) return
    val (from, to) = places.first() to places.last()
    when (tools.pen) {
        SymbolPen.CIRCLE -> drawCircle(accent, hypot(to.x - from.x, to.y - from.y), from, style = line)
        SymbolPen.RECTANGLE -> {
            val start = Offset(minOf(from.x, to.x), minOf(from.y, to.y))
            drawRect(accent, start, Size(maxOf(from.x, to.x) - start.x, maxOf(from.y, to.y) - start.y), style = line)
        }
        else -> drawPoints(places, PointMode.Polygon, accent, line.width, StrokeCap.Round)
    }
}

/** [length] as millimetres, of which each has that many [units], with as many digits as it needs. */
internal fun millimetres(length: Int, units: Double = FlatEye.SHEET_UNITS): String {
    val thousandths = (length / units * THOUSAND).roundToInt()
    return "${thousandths / THOUSAND}.${"${thousandths % THOUSAND}".padStart(DIGITS, '0')}".trimEnd('0').trimEnd('.') + " mm"
}

private const val THOUSAND = 1000
private const val DIGITS = 3

/** The scale at which a small symbol is seen first, where it is four times as large as on a sheet. */
private const val NEAREST = FlatEye.TRUE_SIZE / 400
internal val VIEW_EDGE = 16.dp
private val BESIDE_EYE = 56.dp

/** Keeps the panels clear of the button at the bottom right. */
internal val BELOW_SAVE = 72.dp
