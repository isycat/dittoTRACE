package dittotrace.app

import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dittotrace.painting.FlatEye

/** How far the pointer goes before a press of the middle or right button is a drag, as in dittoCAD. */
internal val MOVES_AFTER = 3.dp

/**
 * Moves and zooms the view of [sight] as a sketch in dittoCAD: a drag with the middle or right button moves it once it went [still]
 * pixels, and the wheel zooms at the pointer. Two fingers move it, and a pinch zooms.
 */
internal class FlatLooks(private val sight: FlatSight, private val still: Float) {
    private var from = Offset.Zero
    private var isDrag = false

    /** Does what [event] asks for over a view of this [size]. */
    fun follow(event: PointerEvent, size: IntSize) {
        val change = event.changes.firstOrNull() ?: return
        when (event.type) {
            PointerEventType.Scroll -> look(event) { it.closer(event.closer, change.position, size) }

            PointerEventType.Press -> {
                from = change.position
                isDrag = false
            }

            PointerEventType.Move -> if (event.changes.count { it.pressed } > 1) {
                pinch(event, size)
            } else if (event.buttons.areToMove) {
                val way = if (isDrag) change.positionChange() else change.position - from
                isDrag = isDrag || way.getDistance() > still
                if (isDrag) look(event) { it.dragged(way.x.toDouble(), way.y.toDouble()) }
            }
        }
    }

    private fun pinch(event: PointerEvent, size: IntSize) {
        val at = event.calculateCentroid()
        if (at == Offset.Unspecified) return
        val way = event.calculatePan()
        look(event) { it.dragged(way.x.toDouble(), way.y.toDouble()).closer(event.calculateZoom().toDouble(), at, size) }
    }

    private fun look(event: PointerEvent, change: (FlatEye) -> FlatEye) {
        sight.eye = sight.eye?.let(change) ?: return
        event.changes.forEach { it.consume() }
    }
}

private val PointerButtons.areToMove get() = isTertiaryPressed || (isSecondaryPressed && !isPrimaryPressed)

/** Closer by [factor] around the pixel [at] in a view of this [size]. */
private fun FlatEye.closer(factor: Double, at: Offset, size: IntSize) = zoomed(factor, at.x - size.width / 2.0, at.y - size.height / 2.0)
