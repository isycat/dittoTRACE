package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.CarriedAtPointer
import com.isycat.compose.ditto.CarriedWords
import com.isycat.compose.ditto.DittoIcons
import dittotrace.painting.FlatEye
import dittotrace.geometry.Box as Extent

/** Says at the pointer what letting go of the name does that is carried over another by [choice], on a sheet seen by [sight]. */
@Composable
internal fun BoxScope.SwapLabel(choice: SheetChoice, sight: FlatSight) {
    val swap = choice.swap ?: return
    var view by remember { mutableStateOf<Rect?>(null) }
    Box(Modifier.matchParentSize().onGloballyPositioned { view = it.boundsInWindow() })
    val way = sight.eye?.placeOf(choice.pointer)?.let { (right, down) -> Offset(right.toFloat(), down.toFloat()) }
    val at = way?.let { view?.center?.plus(it) } ?: return
    val isLocked = swap.command == null
    CarriedAtPointer(at, {
        CarriedWords(swap.says, icon = if (isLocked) DittoIcons.Lock else DittoIcons.SwapHoriz, refused = isLocked)
    }) {}
}

/** Rings the two places of [swap], the one that the carried name takes more strongly. */
internal fun DrawScope.drawSwap(swap: NameSwap?, eye: FlatEye, accent: Color) {
    val (left, taken) = swap?.places ?: return
    drawPlace(left, eye) { start, size, corner -> drawRoundRect(accent, start, size, corner, style = Stroke(1.dp.toPx())) }
    drawPlace(taken, eye) { start, size, corner ->
        drawRoundRect(accent.copy(alpha = TINT), start, size, corner)
        drawRoundRect(accent, start, size, corner, style = Stroke(2.dp.toPx()))
    }
}

private fun DrawScope.drawPlace(box: Extent, eye: FlatEye, draw: DrawScope.(Offset, Size, CornerRadius) -> Unit) {
    val room = 3.dp.toPx()
    val (from, to) = at(box.origin, eye) to at(box.end, eye)
    draw(from - Offset(room, room), Size(to.x - from.x + 2 * room, to.y - from.y + 2 * room), CornerRadius(4.dp.toPx()))
}

private const val TINT = 0.12f
