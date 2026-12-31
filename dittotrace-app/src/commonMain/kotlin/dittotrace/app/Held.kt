package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.isycat.compose.ditto.DittoMotion
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuItem
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye

/** The lines around something that is seen: a [box] with a little room, and [edges] that lie right on it. */
internal class Around(val box: Box? = null, val edges: List<List<Point>> = emptyList())

/** One of the things that lie over each other at a place, as the list under a held press has it. */
internal class Under(
    val name: String,
    val icon: ImageVector? = null,
    /** What tells it from others of the same name. */
    val detail: String = "",
    /** Drawn while the list points at it. */
    val around: Around = Around(),
    /** Lights it, or no longer, where that is not done by what is drawn [around] it. */
    val light: (Boolean) -> Unit = {},
    /** Chooses it, or adds it to what is chosen. */
    val choose: (adds: Boolean) -> Unit,
)

/** The [things] under a press that was held still [at] a place of a view. */
internal class Held(val at: Offset, val things: List<Under>) {
    /** The one that the list points at. */
    var lit: Under? by mutableStateOf(null)
        private set

    fun light(thing: Under?) {
        lit?.light?.invoke(false)
        lit = thing
        thing?.light?.invoke(true)
    }
}

/** The list of what lies under a press that was held still, to choose one through the others. It lights the one it points at. */
@Composable
internal fun HeldList(held: Held, onClose: () -> Unit) {
    val adds = LocalWindowInfo.current.keyboardModifiers.addsToChoice
    val names = numbered(held.things.map { it.name })
    Box(Modifier.offset { held.at.round() }) {
        Menu(onClose) {
            held.things.mapIndexed { i, thing ->
                MenuItem(names[i], thing.icon, detail = thing.detail, onLit = { held.light(thing) }) { thing.choose(adds) }
            }
        }
    }
}

/** [names] with a number behind each that is there more than once. */
internal fun numbered(names: List<String>): List<String> {
    val counts = names.groupingBy { it }.eachCount()
    val seen = HashMap<String, Int>()
    return names.map { name ->
        if (counts.getValue(name) == 1) return@map name
        val number = (seen[name] ?: 0) + 1
        seen[name] = number
        "$name ($number)"
    }
}

/** Whether a press with these keys adds to what is chosen. */
internal val PointerKeyboardModifiers.addsToChoice: Boolean get() = isCtrlPressed || isMetaPressed || isShiftPressed

/** The next event of the press that began at [down] and was heard of at [last], or null once it was held long enough for its list. */
private suspend fun AwaitPointerEventScope.nextOrHeld(down: PointerInputChange, last: Long): PointerEvent? =
    withTimeoutOrNull((DittoMotion.HOLD - (last - down.uptimeMillis)).coerceAtLeast(1)) { awaitPointerEvent() }

/**
 * Follows the press that began at [down] until it is let go, and tells whether it was, as another can take it. What comes
 * of it goes to [onEvent], which says whether the press still stays where it is. One that does so for long enough is [onHeld].
 */
internal suspend fun AwaitPointerEventScope.follow(
    down: PointerInputChange,
    onHeld: () -> Unit,
    onEvent: (PointerEvent, PointerInputChange) -> Boolean,
): Boolean {
    var waits = true
    var last = down.uptimeMillis
    while (true) {
        val event = if (waits) nextOrHeld(down, last) else awaitPointerEvent()
        if (event == null) {
            waits = false
            onHeld()
            continue
        }
        val change = event.changes.firstOrNull { it.id == down.id } ?: return false
        last = change.uptimeMillis
        if (!onEvent(event, change)) waits = false
        if (!change.pressed) return true
    }
}

/** Draws the lines of [around], and gives the places of their corners. */
internal fun DrawScope.drawAround(around: Around, eye: FlatEye): List<Offset> {
    val edge = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round)
    val places = ArrayList<Offset>()
    around.box?.let { box ->
        val (a, b) = at(box.origin, eye) to at(box.end, eye)
        val room = Offset(GAP_AROUND.toPx(), GAP_AROUND.toPx())
        val corner = Offset(minOf(a.x, b.x), minOf(a.y, b.y)) - room
        val far = Offset(maxOf(a.x, b.x), maxOf(a.y, b.y)) + room
        drawRoundRect(ON_COPPER, corner, Size(far.x - corner.x, far.y - corner.y), CornerRadius(4.dp.toPx()), edge)
        places += listOf(corner, far)
    }
    for (line in around.edges) {
        val corners = line.map { at(it, eye) }.apart()
        val path = Path()
        corners.forEachIndexed { i, corner -> if (i == 0) path.moveTo(corner.x, corner.y) else path.lineTo(corner.x, corner.y) }
        path.close()
        drawPath(path, ON_COPPER, style = edge)
        places += corners
    }
    return places
}

private val GAP_AROUND = 3.dp

/** The corners without those that fall on the one before, from which a line can grow a long spike. */
private fun List<Offset>.apart(): List<Offset> = fold(ArrayList(size)) { kept, corner ->
    kept.also { if (it.isEmpty() || (it.last() - corner).getDistance() >= 1f) it += corner }
}
