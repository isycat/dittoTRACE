package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.NetItem
import dittotrace.board.Track
import dittotrace.board.TrackArc
import dittotrace.board.Zone
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PadItem
import dittotrace.board.view.PlacedItem
import dittotrace.geometry.Box
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.Point
import dittotrace.geometry.PolygonSet
import dittotrace.painting.FlatEye

/** What the pointer is over on the board of [document], for the keys to act on it without a press first. */
internal class Pointing(private val document: DesignDocument) {
    private val tools get() = document.tools

    /** What the pointer is over, or null while a tool is in the hand or it is over nothing. */
    val over: Int? get() = last?.takeIf { isAsked }
    private var last: Int? by mutableStateOf(null)

    /** Follows the pointer, which has come to [at], where things up to [reach] away count as hit. */
    fun move(at: Point, reach: Int) {
        last = if (isAsked) tools.choice.picker.at(at, reach).firstOrNull() else null
    }

    private val isAsked: Boolean
        get() = document.wishes[Wishes.Wish.AT_POINTER] && document.side == DesignDocument.Side.BOARD &&
            tools.isFree && tools.choice.carried == null && !tools.asksGap

    fun leave() {
        last = null
    }

    /** Whether a key has something to act on: what is under the pointer, or what is chosen. */
    val hasAim: Boolean get() = over != null || tools.choice.items.isNotEmpty()

    /** Chooses what is under the pointer, unless that is chosen already. */
    fun aim() {
        over?.takeIf { it !in tools.choice.items }?.let { tools.choice.choose(setOf(it)) }
    }

    private val item: PlacedItem? get() = over?.let { document.openBoard?.view?.get(ItemKey(it)) }

    /** The pad, track or via of a net under the pointer, which a track can start on. */
    val hasStart: Boolean
        get() {
            val at = tools.choice.pointer
            val item = item ?: return false
            return if (item is FootprintItem) item.pads.any { it.net > 0 && it.covers(at) } else item.net > 0 && item.item.isTrackOrVia
        }

    /** Where on the track under the pointer a via goes, or null where that is over none. */
    val placeOnTrack: Point?
        get() = when (val track = item?.item) {
            is TrackArc -> null
            is Track -> dittotrace.geometry.Segment(track.start, track.end).nearestPoint(tools.choice.pointer)
            else -> null
        }

    /** What stands beside it: a part with its value, and anything else with its net. */
    val label: String?
        get() {
            val item = item ?: return null
            val about = when (val it = item.item) {
                is Footprint -> it.value
                // It is called by its net already.
                is Zone -> null
                is NetItem -> document.openBoard?.view?.board?.nets?.name(it.net)?.removePrefix("/")
                else -> null
            }
            return listOfNotNull(nameOf(document, setOf(item.key.handle)), about?.takeIf { it.isNotEmpty() }).joinToString(", ")
        }

    /** The edges of it, in the units of the board. */
    val outline: PolygonSet
        get() {
            val set = PolygonSet()
            val item = item ?: return set
            val layer = document.sight.layer.takeIf { it in item.layers } ?: item.layers.firstOrNull { it.isCopper }
            if (layer != null && item !is FootprintItem) item.addTo(set, layer, 0, ACCURACY, ErrorSide.OUTSIDE)
            return set
        }

    /** What it covers, where that is a part, whose outline is its box. */
    val box: Box? get() = item?.let { it as? FootprintItem }?.let { part ->
        part.pads.map(PadItem::box).reduceOrNull(Box::merged)
            ?: part.box
    }

    private companion object {
        const val ACCURACY = 5_000
    }
}

/** Draws the outline of what the pointer is over, and a dark label under it. */
internal fun DrawScope.drawPointed(pointing: Pointing, eye: FlatEye, writer: TextMeasurer, style: TextStyle) {
    val label = pointing.label ?: return
    val box = pointing.box
    val edge = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)
    val places = if (box != null) {
        val (a, b) = at(box.origin, eye) to at(box.end, eye)
        val corner = Offset(minOf(a.x, b.x), minOf(a.y, b.y)) - Offset(GAP_AROUND.toPx(), GAP_AROUND.toPx())
        val far = Offset(maxOf(a.x, b.x), maxOf(a.y, b.y)) + Offset(GAP_AROUND.toPx(), GAP_AROUND.toPx())
        drawRoundRect(ON_COPPER, corner, Size(far.x - corner.x, far.y - corner.y), CornerRadius(4.dp.toPx()), edge)
        listOf(corner, far)
    } else {
        pointing.outline.polygons.flatMap { it.contours }.flatMap { line ->
            val corners = line.indices.map { at(line[it], eye) }.apart()
            val path = Path()
            corners.forEachIndexed { i, corner -> if (i == 0) path.moveTo(corner.x, corner.y) else path.lineTo(corner.x, corner.y) }
            path.close()
            drawPath(path, ON_COPPER, style = edge)
            corners
        }
    }
    if (places.isEmpty()) return
    val text = writer.measure(label, style)
    val room = Size(text.size.width + 16.dp.toPx(), text.size.height + 8.dp.toPx())
    val middle = (places.minOf { it.x } + places.maxOf { it.x }) / 2
    val at = Offset(
        (middle - room.width / 2).coerceIn(0f, maxOf(0f, size.width - room.width)),
        (places.maxOf { it.y } + 6.dp.toPx()).coerceAtMost(size.height - room.height),
    )
    drawRoundRect(LABEL, at, room, CornerRadius(6.dp.toPx()))
    drawText(text, ON_COPPER, at + Offset(8.dp.toPx(), 4.dp.toPx()))
}

private val GAP_AROUND = 3.dp
private val LABEL = Color(0xF20C0B12)

/** The corners without those that fall on the one before, from which a line can grow a long spike. */
private fun List<Offset>.apart(): List<Offset> = fold(ArrayList(size)) { kept, corner ->
    kept.also { if (it.isEmpty() || (it.last() - corner).getDistance() >= 1f) it += corner }
}
