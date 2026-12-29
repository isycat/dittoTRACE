package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import dittotrace.board.BoardText
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.NetItem
import dittotrace.board.Track
import dittotrace.board.TrackArc
import dittotrace.board.Zone
import dittotrace.board.view.DrawnItem
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PlacedItem
import dittotrace.board.view.ZoneItem
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.Point
import dittotrace.geometry.PolygonSet
import dittotrace.painting.FlatEye

/** What the pointer is over on the board of [document], which is what a press there chooses, for the keys to act on it without one. */
internal class Pointing(private val document: DesignDocument) {
    private val tools get() = document.tools
    private val choice get() = tools.choice

    /** The thing that was hit, or the [piece] of a part. An area can be hit [inCopper], away from its edge. */
    private class Hit(val piece: PlacedItem, val inCopper: Boolean) {
        val handle: Int get() = piece.key.handle
    }

    private var last: Hit? by mutableStateOf(null)
    private val hit: Hit? get() = last?.takeIf { isAsked }

    /**
     * What the pointer is over, or null while a tool is in the hand or it is over nothing. It is not an area whose copper is all that is
     * there, which a press chooses but no key acts on.
     */
    val over: Int? get() = hit?.takeIf { !it.inCopper }?.handle

    /** All that a press here chooses, or nothing. */
    val items: Set<Int> get() = hit?.handle?.let { choice.picker.pressed(it, choice.items) }.orEmpty()

    /** Follows the pointer, which has come to [at], where things up to [reach] away count as hit. */
    fun move(at: Point, reach: Int) {
        last = if (isAsked) {
            choice.picker.pieces(at, reach).firstOrNull()?.let { Hit(it, inCopper = false) }
                ?: choice.picker.areaAt(at)?.let { document.openBoard?.view?.get(ItemKey(it)) }?.let { Hit(it, inCopper = true) }
        } else {
            null
        }
    }

    private val isAsked: Boolean
        get() = document.wishes[Wishes.Wish.AT_POINTER] && document.side == DesignDocument.Side.BOARD &&
            tools.isFree && choice.carried == null && !tools.asksGap

    fun leave() {
        last = null
    }

    /** Whether a key has something to act on: what is under the pointer, or what is chosen. */
    val hasAim: Boolean get() = over != null || choice.items.isNotEmpty()

    /** Chooses what is under the pointer, unless that is chosen already. */
    fun aim() {
        over?.takeIf { it !in choice.items }?.let { choice.choose(choice.picker.pressed(it, choice.items)) }
    }

    private val item: PlacedItem? get() = over?.let { document.openBoard?.view?.get(ItemKey(it)) }

    /** The pad, track or via of a net under the pointer, which a track can start on. */
    val hasStart: Boolean
        get() {
            val at = choice.pointer
            val item = item ?: return false
            return if (item is FootprintItem) item.pads.any { it.net > 0 && it.covers(at) } else item.net > 0 && item.item.isTrackOrVia
        }

    /** Where on the track under the pointer a via goes, or null where that is over none. */
    val placeOnTrack: Point?
        get() = when (val track = item?.item) {
            is TrackArc -> null
            is Track -> dittotrace.geometry.Segment(track.start, track.end).nearestPoint(choice.pointer)
            else -> null
        }

    /** The pad that a press chooses, as its part is chosen already. */
    private val pad: ChosenPad?
        get() {
            val handle = hit?.handle?.takeIf { choice.pad == null && choice.items.singleOrNull() == it } ?: return null
            val part = document.openBoard?.view?.get(ItemKey(handle)) as? FootprintItem ?: return null
            return choice.picker.padAt(choice.pointer, handle)?.let { ChosenPad(handle, part.item, it) }
        }

    /** What stands beside it: a part with its value, and anything else with its net. */
    val label: String?
        get() {
            val items = items.ifEmpty { return null }
            val item = items.singleOrNull()?.let { document.openBoard?.view?.get(ItemKey(it)) }
            val pad = pad
            val about = if (pad != null) document.netName(pad.pad.net) else item?.let(document::about)
            return listOfNotNull(pad?.name ?: nameOf(document, items), about?.takeIf { it.isNotEmpty() }).joinToString(", ")
        }

    /** The lines around it, and around the text or note of a part that was hit away from it. */
    val around: List<Around>
        get() {
            val view = document.openBoard?.view ?: return emptyList()
            pad?.let { pad -> return listOfNotNull(view[ItemKey(pad.handle, ItemKey.Part.PAD, pad.index)]?.let(document::around)) }
            val all = items.mapNotNull { view[ItemKey(it)] }.map(document::around)
            val piece = hit?.piece?.takeIf { it.parent != null } ?: return all
            val isBeside = all.mapNotNull { it.box }.none { piece.box in it }
            return if (isBeside) all + document.around(piece) else all
        }
}

/** What the net is called, without the sheet that it is on. */
internal fun DesignDocument.netName(net: Int): String = openBoard?.view?.board?.nets?.name(net)?.removePrefix("/").orEmpty()

/** What tells [item] from others of the same name: the value of a part, and else the net. */
internal fun DesignDocument.about(item: PlacedItem): String = when (val it = item.item) {
    is Footprint -> it.value
    // It is called by its net already.
    is Zone -> ""
    is NetItem -> netName(it.net)
    else -> ""
}

/** The lines around [item] where it is drawn. */
internal fun DesignDocument.around(item: PlacedItem): Around {
    if (item is FootprintItem) return Around(tools.choice.picker.body(item)?.box ?: item.box)
    if (item is DrawnItem && item.parent != null && item.item is BoardText) return Around(item.box)
    val set = if (item is ZoneItem) item.outline else PolygonSet()
    if (item !is ZoneItem) {
        val layers = openBoard?.painting?.layersOf(item, sight.showing).orEmpty()
        val layer = sight.layer.takeIf { it in layers } ?: layers.firstOrNull()
        if (layer != null) item.addTo(set, layer, 0, ACCURACY, ErrorSide.OUTSIDE)
        if (layer == null) item.hole?.addTo(set, ACCURACY, ErrorSide.OUTSIDE)
    }
    return Around(edges = set.polygons.flatMap { it.contours }.map { line -> line.indices.map { line[it] } })
}

private const val ACCURACY = 5_000

/** Draws the outline of what the pointer is over, and a dark label under it. */
internal fun DrawScope.drawPointed(pointing: Pointing, eye: FlatEye, writer: TextMeasurer, style: TextStyle) {
    val label = pointing.label ?: return
    val places = pointing.around.flatMap { drawAround(it, eye) }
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

private val LABEL = Color(0xF20C0B12)
