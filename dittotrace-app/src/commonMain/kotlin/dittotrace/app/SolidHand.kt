package dittotrace.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import dittotrace.board.ItemKey
import dittotrace.painting.SolidPart

/** What presses do on the board of [document] in space, of whose [parts] those are given that are shown. */
internal class SolidHand(private val document: DesignDocument, private val sight: SolidSight, private val parts: () -> List<SolidPart>) {
    private val choice get() = document.tools.choice

    /** The list that a press held still has opened. */
    var held: Held? by mutableStateOf(null)
        private set

    /** The part that the list points at. */
    var lit: Int? by mutableStateOf(null)
        private set

    /** The part that is seen at the pixel [at], or null. */
    fun at(at: Offset): Int? = sight.eye?.ray(at)?.let { ray -> sight.painting?.firstOf(parts(), ray) }?.handle

    fun close() {
        held?.light(null)
        held = null
    }

    private fun press(at: Offset, adds: Boolean) {
        val hit = at(at)
        val others = choice.items
        choice.choose(
            if (!adds) {
                setOfNotNull(hit)
            } else if (hit == null) {
                others
            } else if (hit in others) {
                others - hit
            } else {
                others + hit
            },
        )
    }

    /** Lists all parts at the pixel [at], also those that are hidden by others or by the board. Whether there are any. */
    private fun hold(at: Offset): Boolean {
        val rows = sight.eye?.ray(at)?.let(parts()::along).orEmpty().map { row(it.handle) }
        held = if (rows.isEmpty()) null else Held(at, rows)
        return rows.isNotEmpty()
    }

    private fun row(part: Int): Under {
        val item = document.openBoard?.view?.get(ItemKey(part))
        return Under(
            nameOf(document, setOf(part)),
            detail = item?.let(document::about).orEmpty(),
            light = { isLit -> lit = part.takeIf { isLit } },
        ) { adds -> choice.choose(if (adds) choice.items + part else setOf(part)) }
    }

    /** Hears presses of the main button or a finger that don't become drags. One that opened a list leaves it to that to choose. */
    suspend fun presses(scope: PointerInputScope) = with(scope) {
        val still = STILL.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            val adds = currentEvent.keyboardModifiers.addsToChoice
            var isPress = true
            var isHeld = false
            val isOver = follow(down, { isHeld = hold(down.position) }) { event, change ->
                if (isPress && (event.changes.size > 1 || (change.position - down.position).getDistance() > still)) {
                    isPress = false
                    close()
                }
                isPress
            }
            if (isOver && isPress && !isHeld) press(down.position, adds)
        }
    }
}
