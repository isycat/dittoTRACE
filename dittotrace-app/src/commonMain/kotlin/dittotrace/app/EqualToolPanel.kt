package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Tone
import dittotrace.routing.TuneMode

/** How the waves look that make nets as long as the rule of their group asks. */
@Composable
internal fun EqualToolPanel(job: EqualJob, document: DesignDocument) = OneOffPanel(
    "Match lengths",
    job::apply,
    job::cancel,
    icon = PartIcons.Lengths,
    enabled = job.shown != null,
    why = "There is nothing to add waves to yet",
) {
    PropertyRows {
        PropertyRow("Tune") {
            val equal = job.group.equalLengths
            fun choice(mode: TuneMode, name: String, isPossible: Boolean) =
                Choice(mode, name, enabled = isPossible, tip = if (isPossible || job.hasPairs) "" else "Not a pair")
            PanelChoice(
                listOf(
                    choice(TuneMode.TRACK, "Track", equal.within != null),
                    choice(TuneMode.PAIR, "Pair", equal.within != null && job.hasPairs),
                    choice(TuneMode.SKEW, "Inside a pair", job.hasPairs),
                ),
                job.mode,
            ) { job.mode = it }
        }
        job.within?.let { EqualRuleRow(document, job.group.name, it, job.group.equalLengths.isInTime) }
        WaveRows(job.waves) { job.waves = it }
    }
    job.short.firstOrNull()?.let { net -> NoRoom(job, net, document) }
}

@Composable
private fun NoRoom(job: EqualJob, net: Int, document: DesignDocument) {
    val equal = job.after ?: return
    val less = equal.nets.find { it.net == net }?.let(equal::shortageOf)?.takeIf(equal.words::tells)
    NoticeBar(
        if (less == null) "No room on ${job.nameOf(net)}" else "No room for ${equal.words(less)} more on ${job.nameOf(net)}",
        tone = Tone.Warning,
        actions = listOf(NoticeAction("Show") { job.placeOf(net)?.let(document.sight::lookAt) }),
        inPanel = true,
    )
}
