package dittotrace.app

import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp

/** How far the pointer goes before a press of the main button or a finger is a drag. */
internal val STILL = 8.dp

/** What a drag does to a view in space. */
internal enum class EyeDrag { TURNS, MOVES }

/**
 * What a drag with [buttons] held does, as in every ditto app: the main and the middle one turn the view, and the right one, or the
 * middle one with Shift, moves it. Null where none is held.
 */
internal fun lookOf(buttons: PointerButtons, isShift: Boolean): EyeDrag? = when {
    buttons.isTertiaryPressed -> if (isShift) EyeDrag.MOVES else EyeDrag.TURNS
    buttons.isSecondaryPressed -> EyeDrag.MOVES
    buttons.isPrimaryPressed -> EyeDrag.TURNS
    else -> null
}

/**
 * Turns, moves and zooms the view of [sight]: by the buttons ([lookOf]) and the wheel, by one finger that turns, and by two that move
 * and pinch.
 */
internal suspend fun PointerInputScope.looksAround(sight: SolidSight) {
    val looks = SolidLooks(sight, STILL.toPx())
    awaitPointerEventScope { while (true) looks.follow(awaitPointerEvent()) }
}

/** Follows the pointer over the view of [sight], where a press of the main button or a finger is a drag once it went [still] pixels. */
private class SolidLooks(private val sight: SolidSight, private val still: Float) {
    private var from = Offset.Zero
    private var isDrag = false

    fun follow(event: PointerEvent) {
        val change = event.changes.firstOrNull() ?: return
        when (event.type) {
            PointerEventType.Scroll -> sight.look(event) { it.zoomed(change.closer, change.position) }
            PointerEventType.Press -> if (event.changes.size == 1) {
                from = change.position
                isDrag = false
            }
            PointerEventType.Move -> if (event.changes.count { it.pressed } > 1) pinch(event) else drag(event, change)
        }
    }

    private fun pinch(event: PointerEvent) {
        isDrag = true
        sight.look(event) { it.pinched(event) }
    }

    private fun drag(event: PointerEvent, change: PointerInputChange) {
        val isMouse = change.type == PointerType.Mouse
        val isMain = if (isMouse) event.buttons.isOnlyPrimary else change.pressed
        if (isMain && !isDrag) {
            // A press that shakes a little still chooses what is under it, and turns nothing.
            isDrag = (change.position - from).getDistance() > still
            return
        }
        val held = if (isMouse) lookOf(event.buttons, event.keyboardModifiers.isShiftPressed) else null
        val look = held ?: EyeDrag.TURNS.takeIf { !isMouse && change.pressed } ?: return
        val way = change.positionChange()
        sight.look(event) { if (look == EyeDrag.TURNS) it.turned(way) else it.moved(way) }
    }
}

private val PointerButtons.isOnlyPrimary get() = isPrimaryPressed && !isSecondaryPressed && !isTertiaryPressed

private fun SolidSight.look(event: PointerEvent, change: (SolidEye) -> SolidEye) {
    eye = eye?.let(change) ?: return
    event.changes.forEach { it.consume() }
}

/** Moved and zoomed as two fingers went. */
private fun SolidEye.pinched(event: PointerEvent): SolidEye {
    val at = event.calculateCentroid()
    return if (at == Offset.Unspecified) this else moved(event.calculatePan()).zoomed(event.calculateZoom().toDouble(), at)
}
