package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.CountBadge
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Fact
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.ViewLabel
import com.isycat.compose.ditto.ViewLabelKind
import dittotrace.painting.FlatEye
import dittotrace.schematic.PinType
import dittotrace.schematic.checks.Check
import dittotrace.schematic.checks.Violation

/** Looks for problems again when [open] is another state of the design, while they are looked for. */
@Composable
internal fun LookForProblems(open: OpenSchematic, problems: SheetProblems, accepted: Any) {
    LaunchedEffect(open, problems.isOn, accepted) { if (problems.isOn) problems.look(open) }
}

/** The list of what is wrong, or null where nothing is. */
internal fun problemList(open: OpenSchematic, problems: SheetProblems, again: () -> Unit): PanelSpec? {
    val found = problems.found
    if (!problems.isOn || found.isEmpty()) return null
    return PanelSpec(
        PROBLEMS,
        "Problems",
        onRename = null,
        actions = {
            CountBadge(found.size, asks = problems.errors > 0)
            IconButton(DittoIcons.Refresh, "Check again", again)
        },
    ) {
        val rows = remember(found, open) {
            found.mapIndexed { i, one ->
                val about = open.schematic.involvedIn(one).joinToString(", ") { it.words }
                ListItem(i, one.check.words, picture = { LevelIcon(problems.isError(one)) }, about = about)
            }
        }
        ItemList(rows, found.indexOf(problems.chosen).takeIf { it >= 0 }, { at -> problems.choose(at?.let(found::get)) })
    }
}

@Composable
private fun LevelIcon(isError: Boolean) = Icon(
    if (isError) DittoIcons.Error else DittoIcons.Warning,
    label = if (isError) "Error" else "Warning",
    tint = if (isError) Ditto.colors.error else Ditto.colors.warning,
)

/** The panel of the [problem] that is looked at. */
internal fun problemPanel(open: OpenSchematic, problems: SheetProblems, problem: Violation) =
    PanelSpec(PROBLEM, problem.check.words, onRename = null) {
        val involved = remember(open, problem) { open.schematic.involvedIn(problem) }
        PropertyRows {
            involved.take(ORDER.size).forEachIndexed { i, one ->
                val name = if (involved.size > 1) {
                    ORDER[i]
                } else if (one.pin != null) {
                    "Pin"
                } else {
                    "What"
                }
                PropertyRow(name) {
                    ReadValue(one.words, Modifier.weight(1f))
                    Button("Choose", { problems.chooseItem(one.id) })
                }
            }
            involved.singleOrNull()?.pin?.let { pin ->
                PropertyRow("Type") { ReadValue(pin.type.words, Modifier.weight(1f)) }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Button("Allow this one", problems::allow)
            if (problem.check == Check.PIN_NOT_CONNECTED) Button("Mark as unused", problems::markUnused)
        }
    }

private val ORDER = listOf("First", "Second", "Third")

/** A ring around the place of the [problem], and what is wrong there. */
@Composable
internal fun ProblemMark(open: OpenSchematic, problem: Violation, eye: FlatEye) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    val pin = remember(open, problem) { open.schematic.involvedIn(problem).firstOrNull()?.pin }
    ViewLabel(
        inPlace(problem, pin),
        Modifier.offset {
            val x = (problem.at.x / eye.units - eye.x) / eye.scale
            val y = (problem.at.y / eye.units - eye.y) / eye.scale
            IntOffset(x.toInt(), (y + (RING + LABEL_OFF).toPx()).toInt())
        },
        ViewLabelKind.Fault,
    )
}

internal fun DrawScope.drawRing(at: Offset, colour: Color) = drawCircle(colour, RING.toPx(), at, style = Stroke(2.dp.toPx()))

private val RING = 14.dp
private val LABEL_OFF = 16.dp

/** The status text [about] what is seen, after how many errors and warnings there are and a dot in the colour of the worst. */
internal fun withProblems(problems: SheetProblems, about: String): Fact {
    if (!problems.isOn) return Fact(about)
    val errors = problems.errors
    val counts = listOfNotNull(counted(errors, "error"), counted(problems.found.size - errors, "warning"))
    val worst = if (errors > 0) {
        Tone.Failed
    } else if (counts.isEmpty()) {
        Tone.Good
    } else {
        Tone.Warning
    }
    return Fact("${counts.joinToString(", ").ifEmpty { "No problems" }} \u00b7 $about", state = worst)
}

private fun counted(number: Int, one: String): String? = if (number == 0) {
    null
} else if (number == 1) {
    "1 $one"
} else {
    "$number ${one}s"
}

private val PinType.words: String get() = when (this) {
    PinType.INPUT -> "In"
    PinType.OUTPUT -> "Out"
    PinType.BIDIRECTIONAL -> "Both ways"
    PinType.TRI_STATE -> "Three states"
    PinType.PASSIVE -> "Passive"
    PinType.FREE -> "Free"
    PinType.UNSPECIFIED -> "Not said"
    PinType.POWER_INPUT -> "Power in"
    PinType.POWER_OUTPUT -> "Power out"
    PinType.OPEN_COLLECTOR -> "Open collector"
    PinType.OPEN_EMITTER -> "Open emitter"
    PinType.NO_CONNECT -> "Not connected"
}
