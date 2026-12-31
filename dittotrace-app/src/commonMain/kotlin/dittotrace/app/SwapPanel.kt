package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Tone
import dittotrace.board.Footprint

/** Which gates or pins of a part are swapped, and what that is good for. */
@Composable
internal fun SwapPanel(job: SwapJob) = OneOffPanel(
    "Swap pins and gates",
    job::apply,
    job::cancel,
    main = job.chosen?.let { "Swap ${it.words}" } ?: "Swap",
    enabled = job.chosen != null,
) {
    PropertyRows {
        PropertyRow("Part") {
            SelectField(
                job.parts.map { (handle, part) -> Option(handle, part.inWords) },
                job.part ?: -1,
                job::choosePart,
                "Part",
                Modifier.weight(1f),
            )
        }
        PropertyRow("Swap") {
            SegmentedChoice(
                listOf(Choice(true, "Gates", enabled = job.hasGates, tip = "This part has no two gates alike"), Choice(false, "Pins")),
                job.isOfGates,
                job::swapGates,
            )
        }
    }
    Swaps(job)
    if (job.hasSchematic) SwitchRow("Change the schematic too", job.changesSchematic, { job.changesSchematic = it })
    job.refusal?.let { NoticeBar(it, tone = Tone.Warning, about = "Swap on the board alone, or wire it by hand", inPanel = true) }
}

@Composable
private fun ColumnScope.Swaps(job: SwapJob) {
    val swaps = job.swaps
    if (swaps == null) {
        LoadingMark(Modifier.align(Alignment.CenterHorizontally))
    } else if (swaps.isEmpty()) {
        EmptyState("Nothing here can be swapped", Modifier.fillMaxWidth().padding(vertical = 12.dp))
    } else {
        Box(Modifier.fillMaxWidth().heightIn(max = SWAPS).verticalScroll(rememberScrollState())) {
            ItemList(
                swaps.mapIndexed { i, swap -> ListItem(i, swap.words, icon = DittoIcons.SwapHoriz, about = crossingsInWords(swap.fewer)) },
                swaps.indexOf(job.chosen).takeIf { it >= 0 },
                { i -> i?.let(swaps::getOrNull)?.let(job::choose) },
            )
        }
    }
}

private val Footprint.inWords: String get() = listOf(reference, value).filter { it.isNotEmpty() }.joinToString(", ")

private fun crossingsInWords(fewer: Int): String = when {
    fewer == 0 -> "As many crossings"
    fewer == 1 || fewer == -1 -> "1 ${if (fewer > 0) "fewer" else "more"} crossing"
    fewer > 0 -> "$fewer fewer crossings"
    else -> "${-fewer} more crossings"
}

private val SWAPS = 280.dp
