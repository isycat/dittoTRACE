package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.AxisField
import com.isycat.compose.ditto.Dial
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PairField
import com.isycat.compose.ditto.Part
import com.isycat.compose.ditto.PropertyRow
import dittotrace.geometry.Angle
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt

/** A row for a place or a way on the board, across and down. */
@Composable
internal fun PlaceRow(name: String, place: Point, step: Double = LENGTH_STEP, onSet: (Point) -> Unit) = AxisField(
    name,
    placed(place.x) { onSet(Point(it, place.y)) },
    placed(place.y) { onSet(Point(place.x, it)) },
    unit = Measure.Millimetres,
    step = step,
    decimals = LENGTH_DECIMALS,
)

/** A row for two lengths that belong together, each marked by one of the [words]. */
@Composable
internal fun LengthsRow(name: String, words: Pair<String, String>, first: Part, second: Part) = PairField(
    name,
    words,
    first,
    second,
    unit = Measure.Millimetres,
    step = LENGTH_STEP,
    decimals = LENGTH_DECIMALS,
)

/** A row for how far something is turned, or null where several things differ. The hand of the dial needs one angle to point at. */
@Composable
internal fun TurnRow(angle: Angle?, onSet: (Angle) -> Unit) = PropertyRow("Rotate") {
    if (angle != null) Dial(angle.degrees, { onSet(Angle(it)) }, "Rotate")
    NumberField(angle?.degrees, { onSet(Angle(it)) }, "Rotate", Modifier.weight(1f), Measure.Degrees, placeholder = MIXED)
}

private fun placed(length: Int, onSet: (Int) -> Unit) =
    Part(length / FlatEye.BOARD_UNITS, { onSet((it * FlatEye.BOARD_UNITS).roundToInt()) })

/** A [length] in nanometres in such a row, which is never less than the [least]. It is null where several things differ. */
internal fun length(length: Int?, least: Int = 1, onSet: (Int) -> Unit) = Part(
    length?.let { it / FlatEye.BOARD_UNITS },
    { value -> (value * FlatEye.BOARD_UNITS).roundToInt().let { if (it >= least) onSet(it) } },
)

/** What marks how wide and how high something is. */
internal val WIDE_AND_HIGH = "W" to "H"
internal val SIZE_AND_DRILL = "Size" to "Drill"
internal val WIDE_AND_GAP = "Wide" to "Gap"

private const val LENGTH_STEP = 0.05
private const val LENGTH_DECIMALS = 4
