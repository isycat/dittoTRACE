package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.HeadsUp
import com.isycat.compose.ditto.Text
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import kotlin.math.absoluteValue
import kotlin.math.roundToLong

/** How far something is from where a drag began, large, with an edge and a glow in the dark so that it reads on any copper. */
@Composable
internal fun DragNumber(change: String, modifier: Modifier) = Box(modifier) {
    val style = Ditto.type.headsUp.copy(fontFeatureSettings = "tnum")
    with(LocalDensity.current) {
        Box(Modifier.clearAndSetSemantics { }) {
            for (blur in GLOWS) {
                Text(
                    change,
                    style = style.copy(shadow = Shadow(Color.Black, Offset.Zero, blur.toPx())),
                    color = Color.Black,
                )
            }
            val edge = Stroke(EDGE.toPx(), join = StrokeJoin.Round)
            Text(change, style = style.copy(drawStyle = edge), color = Color.Black)
        }
    }
    HeadsUp(change)
}

private val EDGE = 4.dp
private val GLOWS = listOf(5.dp, 14.dp, 28.dp)

/** A way on the board in words, as `+1.5, −0.2 mm`. */
internal fun wayInWords(way: Point): String = "${signed(way.x)}, ${signed(way.y)} mm"

private fun signed(length: Int): String {
    val thousandths = (length / FlatEye.BOARD_UNITS * THOUSAND).roundToLong()
    val sign = if (thousandths < 0) "\u2212" else "+"
    val rest = (thousandths.absoluteValue % THOUSAND).toString().padStart(3, '0').trimEnd('0')
    return "$sign${thousandths.absoluteValue / THOUSAND}${if (rest.isEmpty()) "" else ".$rest"}"
}

private const val THOUSAND = 1_000
