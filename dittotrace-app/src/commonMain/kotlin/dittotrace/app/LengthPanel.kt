package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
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
import com.isycat.compose.ditto.pressable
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
    LengthList {
        for (row in job.rows) {
            LengthListRow(
                row.name.shortIn(job),
                tenths(row.now),
                shares = (row.now / most).toFloat() to (row.wanted / most).toFloat(),
                mark = { LengthMark(row.matches, "Too short") },
            )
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

/** Rows that say how long nets are, one under the other. */
@Composable
internal fun LengthList(rows: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(1.dp)) { rows() }

/**
 * The row of a net that is so long, in [words]. Its bar has the [shares] of the longest that it comes to and that it is to have, and is
 * left out without them.
 */
@Composable
internal fun LengthListRow(
    name: String,
    words: String,
    shares: Pair<Float, Float>?,
    mark: @Composable () -> Unit,
    isOn: Boolean = false,
    isShort: Boolean = false,
    nameWidth: Dp = 64.dp,
    onPress: (() -> Unit)? = null,
) {
    val colors = Ditto.colors
    val shape = RoundedCornerShape(8.dp)
    val ink = if (isOn) colors.onSecondaryContainer else colors.onSurface
    Row(
        Modifier.fillMaxWidth().height(32.dp).clip(shape)
            .then(if (isOn) Modifier.background(colors.secondaryContainer) else Modifier)
            .then(if (onPress != null) Modifier.pressable(shape) { onPress() } else Modifier)
            .padding(start = 6.dp, end = 4.dp),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically,
    ) {
        Text(name, Modifier.width(nameWidth), color = ink)
        val bar = Modifier.weight(1f)
        if (shares == null) {
            Spacer(bar)
        } else {
            val colour = if (isOn) {
                colors.primary
            } else if (isShort) {
                colors.warning
            } else {
                colors.outline
            }
            LengthBar(shares.first, shares.second, bar, colour)
        }
        MeasuredText(words, Modifier.width(58.dp), color = if (isShort && !isOn) colors.warning else ink, align = TextAlign.End)
        mark()
    }
}

/** What was measured, as "14.2 mm", with its unit as fields have it: close to the number, smaller and quiet. */
@Composable
internal fun MeasuredText(
    words: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Ditto.type.body,
    color: Color = Ditto.colors.onSurface,
    align: TextAlign = TextAlign.Unspecified,
) {
    val quiet = Ditto.colors.onSurfaceVariant
    val number = words.substringBeforeLast(' ')
    val unit = words.removePrefix(number).trim()
    if (unit.isEmpty()) return Text(words, modifier, style, color, align = align)
    val small = style.fontSize * UNIT_SIZE
    Text(
        buildAnnotatedString {
            append(number.dropLast(1))
            withStyle(SpanStyle(letterSpacing = small * UNIT_GAP)) { append(number.takeLast(1)) }
            withStyle(SpanStyle(color = quiet, fontSize = small, fontWeight = FontWeight.Normal)) { append(unit) }
        },
        modifier,
        style,
        color,
        align = align,
    )
}

private const val UNIT_SIZE = 0.9f
private const val UNIT_GAP = 0.13f

/** Says that a net matches, or [why] it doesn't yet. */
@Composable
internal fun LengthMark(matches: Boolean, why: String) = if (matches) {
    Icon(DittoIcons.CheckCircle, "Matches", size = MARK, tint = Ditto.colors.success)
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
    (frames[row.net]?.top ?: placeOf(row))?.let { it to "+${tenths(row.added)}" }
}

private val BAR = 6.dp
private val MARK = 14.dp

/** So much of the bar is what is wanted or the longest net. */
internal const val FULL = 0.97

/** Under this, in nanometres, nothing is said of what was added. */
private const val LEAST_ADDED = 50_000.0
