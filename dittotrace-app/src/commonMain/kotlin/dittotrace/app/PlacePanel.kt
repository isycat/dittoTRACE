package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.Footprint
import dittotrace.geometry.Angle
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt

/** Where [part] is on the board, also while it is carried, and what becomes of its tracks when it moves. */
@Composable
internal fun PlacePanel(part: Footprint, tools: BoardTools, onFootprint: () -> Unit) = PropertyRows {
    val choice = tools.choice
    val edits = tools.edits
    val at = part.at + (choice.carried ?: Point.ZERO)
    PropertyRow("Position") {
        NumberField(at.x / FlatEye.BOARD_UNITS, {
            edits.place(Point(units(it), at.y))
        }, "Position across", Modifier.weight(1f), Measure.Millimetres, step = STEP)
        NumberField(at.y / FlatEye.BOARD_UNITS, {
            edits.place(Point(at.x, units(it)))
        }, "Position down", Modifier.weight(1f), Measure.Millimetres, step = STEP)
    }
    // The hole is all there is to it, so its size is at hand without choosing it in there.
    val handle = choice.items.singleOrNull()
    if (part.isHole &&
        handle != null
    ) {
        HoleRow(part.pads.single()) { width -> choice.changePad(ChosenPad(handle, part, 0)) { drilled(width) } }
    }
    PropertyRow("Turn") {
        NumberField(part.transform.rotation.degrees, { edits.turnTo(Angle(it)) }, "Turn", Modifier.weight(1f), Measure.Degrees)
    }
    PropertyRow("Side") {
        PanelChoice(listOf(Choice(false, "Front"), Choice(true, "Back")), part.isOnBack, { if (it != part.isOnBack) edits.flip() })
    }
    PropertyRow("Tracks") {
        PanelChoice(listOf(Choice(true, "Stay on"), Choice(false, "Let go")), choice.tracksFollow, { choice.tracksFollow = it })
    }
    SwitchRow("Push tracks aside", tools.routing.pushes, { tools.togglePush() })
    SwitchRow("Locked", part.isLocked, { edits.lock(it) })
    if (!part.isHole) Button(OPEN_FOOTPRINT, onFootprint, Modifier.fillMaxWidth())
}

private fun units(millimetres: Double) = (millimetres * FlatEye.BOARD_UNITS).roundToInt()

private const val STEP = 0.1
