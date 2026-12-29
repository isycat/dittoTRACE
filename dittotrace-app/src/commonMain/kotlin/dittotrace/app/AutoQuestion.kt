package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.Answer
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.CountBadge
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import dittotrace.autorouting.OpenJoint
import dittotrace.board.Via
import dittotrace.model.Severity

/** What is asked about what came of [job], or null before it is through. The last answer is the one that helps most. */
internal fun questionOf(job: AutoJob): Question? {
    val outcome = job.outcome ?: return null
    val undo = Answer("Undo", onClick = job::undo)
    val again = Answer("Trace again", onClick = job::start)
    val keep = Answer("Keep", onClick = job::keep)
    val anyway = Answer("Keep anyway", onClick = job::keep)
    val question = when (outcome) {
        AutoOutcome.DONE -> Question(job.tracedInWords(), job.madeInWords(), PartIcons.AutoTrace, listOf(undo, again, keep))
        AutoOutcome.FAULTS -> Question(
            "Every net is connected, ${many(job.result?.faults.orEmpty().size, "problem")} left",
            "The board does not pass its checks yet",
            DittoIcons.Warning,
            listOf(undo, anyway, again),
        )
        AutoOutcome.STUCK -> Question(
            "This may be a dead end",
            job.stuck?.let { "${job.nameOfNet(it)} found no way through" } ?: job.leftInWords(),
            DittoIcons.Warning,
            listOf(undo, anyway, again),
        )
        AutoOutcome.STOPPED ->
            Question("Stopped before the end", job.leftInWords(), PartIcons.AutoTrace, listOf(undo, again, keep))
        AutoOutcome.IMPOSSIBLE -> Question(
            "This cannot be finished as it is",
            "${job.nameOfNet(job.missing.first().net)} has no way through, wherever the other tracks go.\n" +
                "Move a part or change a rule first.",
            DittoIcons.Error,
            listOf(undo, anyway),
        )
    }
    return if (job.isShort) Question(question.text, question.about, null, question.answers) else question
}

private fun AutoJob.tracedInWords() = "${netsToTrace.singleOrNull()?.let(::nameOfNet) ?: "All $netCount nets"} traced"

private fun AutoJob.leftInWords(): String {
    val left = netCount - connected
    return "$left of ${many(netCount, "net")} ${if (left == 1) "is" else "are"} not connected"
}

/** The vias and the length of the tracks that were made, with all vias there are now where some were there before. */
private fun AutoJob.madeInWords(): String {
    val new = result?.vias ?: 0
    val all = known.view.board.all<Via>().size
    val vias = if (isShort || all == new) many(new, "via") else "$new new ${if (new == 1) "via" else "vias"}, $all total"
    return "$vias, ${tracksInWords(traced)}, no problems"
}

/** What stands beside the question about [job]: what is left at the left, and at the right what can be set or looked at. */
internal fun autoPanels(job: AutoJob): List<PanelSpec> {
    val outcome = job.outcome.takeIf { !job.isShort } ?: return emptyList()
    val left = when (outcome) {
        AutoOutcome.DONE -> null
        AutoOutcome.FAULTS -> {
            val faults = job.result?.faults.orEmpty()
            PanelSpec(PROBLEMS, "Problems", onRename = null, actions = { CountBadge(faults.size) }) { Faults(job) }
        }
        else -> PanelSpec(UNCONNECTED, "Not connected", onRename = null, actions = { CountBadge(job.missing.size) }) { Missing(job) }
    }
    val right = when (outcome) {
        AutoOutcome.DONE -> PanelSpec(AUTO, "Auto trace", onRename = null, icon = PartIcons.AutoTrace) { BeforeAndAfter(job) }
        AutoOutcome.STUCK, AutoOutcome.STOPPED -> PanelSpec(AUTO, "Trace again with", onRename = null) {
            PropertyRows {
                LayersRow(job)
                ViasRow(job)
                MoveSwitch(job)
            }
        }
        else -> null
    }
    return listOfNotNull(left, right)
}

@Composable
private fun BeforeAndAfter(job: AutoJob) = PropertyRows {
    PropertyRow("Show") {
        PanelChoice(listOf(Choice(false, "Traced"), Choice(true, "Before")), job.showsBefore, { job.showsBefore = it })
    }
}

@Composable
private fun Faults(job: AutoJob) {
    val board = job.known.view.board
    ItemList(
        job.result?.faults.orEmpty().mapIndexed { i, fault ->
            ListItem(i, fault.check.words, about = fault.where(board), picture = { LevelIcon(fault.severity == Severity.ERROR) })
        },
        null,
        {},
    )
}

@Composable
private fun Missing(job: AutoJob) {
    val joints = job.missing.take(MOST_ROWS)
    ItemList(
        joints.mapIndexed { i, joint ->
            ListItem(i, job.nameOfNet(joint.net), about = joint.inWords(job), picture = {
                LevelIcon(joint.reason == OpenJoint.Reason.IMPOSSIBLE)
            })
        },
        null,
        { i -> i?.let(joints::getOrNull)?.let(job::lookAt) },
    )
}

/** Between what it is missing, and why, as "U6 to J9, no room beside the others". */
private fun OpenJoint.inWords(job: AutoJob): String {
    fun name(end: OpenJoint.End) = job.known.view.board.nameOf(end.item, " on ").substringBefore(',').substringBefore(" on ")
    val why = when (reason) {
        OpenJoint.Reason.IMPOSSIBLE -> "impossible"
        OpenJoint.Reason.NO_WAY -> "no way found"
        OpenJoint.Reason.NO_ROOM -> "no room beside the others"
        OpenJoint.Reason.OUT_OF_AREA -> "outside the area"
        OpenJoint.Reason.OUT_OF_BOARD -> "outside the board"
        OpenJoint.Reason.TOO_MANY_VIAS -> "needs more vias"
        OpenJoint.Reason.STOPPED -> "stopped before"
    }
    return "${name(from)} to ${name(to)}, $why"
}

private const val MOST_ROWS = 100
