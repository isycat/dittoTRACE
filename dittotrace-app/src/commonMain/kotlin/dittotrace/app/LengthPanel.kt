package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tone
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import dittotrace.routing.MeanderSettings
import kotlin.math.roundToInt

private enum class WaveSide { BOTH, LEFT, RIGHT }

/** What the lengths are matched to, and how the waves look. */
@Composable
internal fun LengthPanel(job: LengthJob) = OneOffPanel(
    "Match lengths",
    job::apply,
    job::cancel,
    icon = PartIcons.Lengths,
    enabled = job.shown != null,
    why = "There is nothing to add waves to yet",
) {
    PropertyRows {
        val wishes = job.wishes
        val waves = wishes.waves
        if (job.hasPairs) {
            PropertyRow("Tune") {
                PanelChoice(
                    listOf(Choice(false, "Track"), Choice(true, "Inside a pair")),
                    wishes.isInsidePairs,
                    { job.wishes = wishes.copy(isInsidePairs = it) },
                )
            }
        }
        if (!wishes.isInsidePairs) PropertyRow("Match") { ModelField(job) }
        if (job.hasChains) {
            SwitchRow("Follow through resistors", wishes.followsResistors, { job.wishes = wishes.copy(followsResistors = it) })
        }
        PropertyRow("Within") { LengthField("Within", wishes.within) { job.wishes = wishes.copy(within = it) } }
        WaveRows(waves) { job.wishes = wishes.copy(waves = it) }
    }
}

/** How the [waves] look that make a track longer. */
@Composable
internal fun WaveRows(waves: MeanderSettings, onChange: (MeanderSettings) -> Unit) {
    fun wave(change: MeanderSettings.() -> MeanderSettings) = onChange(waves.change())
    PropertyRow("Wave height") {
        LengthField("Wave height", waves.mostAmplitude) { wave { copy(mostAmplitude = maxOf(it, leastAmplitude)) } }
    }
    PropertyRow("Gap") { LengthField("Gap", waves.spacing) { wave { copy(spacing = it) } } }
    PropertyRow("Corners") {
        PanelChoice(listOf(Choice(true, "Round"), Choice(false, "45°")), waves.isRounded, { wave { copy(isRounded = it) } })
    }
    PropertyRow("Side") {
        val side = when {
            !waves.isSingleSided -> WaveSide.BOTH
            waves.firstSide == MeanderSettings.Side.LEFT -> WaveSide.LEFT
            else -> WaveSide.RIGHT
        }
        PanelChoice(listOf(Choice(WaveSide.BOTH, "Both"), Choice(WaveSide.LEFT, "Left"), Choice(WaveSide.RIGHT, "Right")), side, {
            val first = if (it == WaveSide.RIGHT) MeanderSettings.Side.RIGHT else MeanderSettings.Side.LEFT
            wave { copy(isSingleSided = it != WaveSide.BOTH, firstSide = first) }
        })
    }
}

/** The net whose length the others are to have. */
@Composable
private fun RowScope.ModelField(job: LengthJob) {
    val longest = job.rows.maxByOrNull { it.before }?.let { "Longest, ${it.name.shortIn(job)}" } ?: "Longest"
    SelectField(
        listOf(Option(LONGEST, longest)) + job.names.map { (net, name) -> Option(net, name) },
        job.wishes.model ?: LONGEST,
        { job.wishes = job.wishes.copy(model = it.takeIf { net -> net != LONGEST }) },
        "Match",
        Modifier.weight(1f),
    )
}

private const val LONGEST = -1

@Composable
private fun RowScope.LengthField(name: String, length: Int, onSet: (Int) -> Unit) = NumberField(
    length / FlatEye.BOARD_UNITS,
    { if (it > 0) onSet((it * FlatEye.BOARD_UNITS).roundToInt()) },
    name,
    Modifier.weight(1f),
    unit = Measure.Millimetres,
    step = LENGTH_STEP,
)

private const val LENGTH_STEP = 0.05

/** How long each net is, against the length that is wanted, and which have no room to become that long. */
@Composable
internal fun LengthRows(job: LengthJob, document: DesignDocument) {
    val most = job.rows.maxOf { maxOf(it.now, it.wanted) } / FULL
    for (row in job.rows) {
        Row(Modifier.fillMaxWidth().height(LENGTH_ROW), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(row.name.shortIn(job), Modifier.width(64.dp))
            LengthBar((row.now / most).toFloat(), (row.wanted / most).toFloat(), Modifier.weight(1f))
            Text(tenths(row.now), Modifier.width(58.dp), align = TextAlign.End)
            LengthMark(row.matches, "Too short")
        }
    }
    job.rows.filter { !it.matches }.maxByOrNull { it.missing }?.let { row ->
        NoticeBar(
            "No room for ${tenths(row.missing)} more on ${row.name.shortIn(job)}",
            tone = Tone.Warning,
            actions = listOf(NoticeAction("Show") { job.placeOf(row)?.let(document.sight::lookAt) }),
            inPanel = true,
        )
    }
}

/** Says that a net matches, or [why] it doesn't yet. */
@Composable
internal fun LengthMark(matches: Boolean, why: String) = if (matches) {
    Icon(DittoIcons.Check, "Matches", size = MARK, tint = Ditto.colors.success)
} else {
    Icon(DittoIcons.Remove, why, size = MARK)
}

@Composable
internal fun LengthBar(share: Float, wanted: Float, modifier: Modifier, colour: Color = Ditto.colors.outline) =
    Box(modifier.height(BAR + 8.dp), Alignment.CenterStart) {
        val round = RoundedCornerShape(BAR / 2)
        Box(Modifier.fillMaxWidth().height(BAR).background(Ditto.colors.well, round))
        Box(Modifier.fillMaxWidth(share).height(BAR).background(colour, round))
        Box(Modifier.fillMaxHeight().atShare(wanted).width(2.dp).background(Ditto.colors.onSurface))
    }

/** Stands at [share] of the width around it. */
private fun Modifier.atShare(share: Float) = layout { measurable, limits ->
    val mark = measurable.measure(limits.copy(minWidth = 0))
    layout(limits.maxWidth, mark.height) { mark.place(((limits.maxWidth - mark.width) * share).roundToInt(), 0) }
}

/** The name without what all nets of the [job] have before it. */
private fun String.shortIn(job: LengthJob): String = removePrefix(job.title).trimStart('_', '-').ifEmpty { this }

/** Where on the board how much was added, for the labels there. */
internal fun LengthJob.labels(): List<Pair<Point, String>> = rows.filter { it.added > LEAST_ADDED }.mapNotNull { row ->
    placeOf(row)?.let { it to "+${tenths(row.added)}" }
}

internal val LENGTH_ROW = 28.dp
private val BAR = 6.dp
private val MARK = 14.dp

/** So much of the bar is what is wanted or the longest net. */
internal const val FULL = 0.97

/** Under this, in nanometres, nothing is said of what was added. */
private const val LEAST_ADDED = 50_000.0
