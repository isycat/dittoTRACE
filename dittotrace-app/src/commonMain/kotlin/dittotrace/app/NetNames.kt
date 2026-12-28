package dittotrace.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import dittotrace.board.Track
import dittotrace.board.view.BoardView
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import dittotrace.painting.Showing
import dittotrace.painting.copperLayers
import kotlin.math.PI
import kotlin.math.atan2

/** Writes the name of its net along each track that is wide and long enough for it, but not on those that are [gone]. */
internal fun DrawScope.drawNetNames(view: BoardView, showing: Showing, eye: FlatEye, gone: Set<Int>, writer: TextMeasurer) {
    val half = Point((size.width * eye.scale * eye.units / 2).toInt(), (size.height * eye.scale * eye.units / 2).toInt())
    val middle = Point((eye.x * eye.units).toInt(), (eye.y * eye.units).toInt())
    val seen = Box.ofCorners(middle - half, middle + half)
    for (layer in copperLayers(view.board.layers.copperCount)) {
        if (layer in showing.hidden) continue
        view.forEach(layer, seen) { item ->
            val track = item.item as? Track ?: return@forEach
            val high = (track.width / eye.units / eye.scale * TEXT_SHARE).toFloat()
            if (high >= LEAST_HIGH && item.key.handle !in gone) {
                drawAlong(at(track.start, eye), at(track.end, eye), view.board.nets.name(track.net).substringAfterLast('/'), high, writer)
            }
        }
    }
}

private fun DrawScope.drawAlong(from: Offset, to: Offset, name: String, high: Float, writer: TextMeasurer) {
    if (name.isEmpty()) return
    val text = writer.measure(name, TextStyle(INK, minOf(high, MOST_HIGH).toSp()), softWrap = false)
    if (text.size.width > (to - from).getDistance()) return
    val (left, right) = if (from.x <= to.x) from to to else to to from
    val angle = (atan2(right.y - left.y, right.x - left.x) * HALF_TURN / PI).toFloat()
    val middle = (left + right) / 2f
    withTransform({ rotate(angle, middle) }) {
        drawText(text, topLeft = middle - Offset(text.size.width / 2f, text.size.height / 2f))
    }
}

private val INK = Color(0xFF14131B)
private const val HALF_TURN = 180

/** How much of the width of a track its text takes. */
private const val TEXT_SHARE = 0.7

/** The least and the most pixels that a text is high. */
private const val LEAST_HIGH = 8f
private const val MOST_HIGH = 16f
