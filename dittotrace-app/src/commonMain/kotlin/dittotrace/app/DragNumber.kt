package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.HeadsUp
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import kotlin.math.absoluteValue
import kotlin.math.roundToLong

/** How far something is from where a drag began, large. */
@Composable
internal fun DragNumber(change: String, modifier: Modifier) = Box(modifier) { HeadsUp(change) }

/** A way on the board in words, as `+1.5, −0.2 mm`. */
internal fun wayInWords(way: Point): String = "${signed(way.x)}, ${signed(way.y)} mm"

private fun signed(length: Int): String {
    val thousandths = (length / FlatEye.BOARD_UNITS * THOUSAND).roundToLong()
    val sign = if (thousandths < 0) "\u2212" else "+"
    val rest = (thousandths.absoluteValue % THOUSAND).toString().padStart(3, '0').trimEnd('0')
    return "$sign${thousandths.absoluteValue / THOUSAND}${if (rest.isEmpty()) "" else ".$rest"}"
}

private const val THOUSAND = 1_000
