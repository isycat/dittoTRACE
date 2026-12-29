package dittotrace.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Answer
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.ProgressBar
import com.isycat.compose.ditto.Prompt
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tone
import dittotrace.autorouting.AutoRouteOptions
import dittotrace.autorouting.AutoRouteStatus
import dittotrace.autorouting.OpenJoint
import dittotrace.board.Via
import dittotrace.model.LayerSet
import dittotrace.model.Severity

/** Everything about tracing by itself, from its bounds to what came of it. */
@Composable
internal fun AutoPanel(job: AutoJob) {
    val outcome = job.outcome
    when {
        job.isPrompt -> AutoPrompt(job)
        outcome != null -> AutoResult(job, outcome)
        job.isRunning -> OneOffPanel(TITLE, job::stop, job::cancel, main = "Stop", icon = PartIcons.AutoTrace) { Running(job.progress) }
        else -> OneOffPanel(
            TITLE,
            job::start,
            job::cancel,
            main = "Trace ${many(job.netCount, "net")}",
            icon = PartIcons.AutoTrace,
            enabled = job.netCount > 0 && (!job.isInArea || job.area != null),
            why = if (job.netCount == 0) "Every net is routed" else "Draw the area on the board first",
        ) { Bounds(job) }
    }
}

private const val TITLE = "Auto trace"

/** Asks whether what came of the chosen nets is kept. */
@Composable
private fun AutoPrompt(job: AutoJob) {
    val undo = Answer("Undo", onClick = job::cancel)
    val again = Answer("Trace again", onClick = job::start)
    val stuck = job.stuck
    if (stuck != null) {
        Prompt(
            "This may be a dead end",
            listOf(undo, Answer("Keep anyway", onClick = job::keep), again),
            about = "${job.nameOfNet(stuck)} found no way through",
        )
        return
    }
    val name = job.netsToTrace.singleOrNull()?.let(job::nameOfNet) ?: "All ${job.netCount} nets"
    Prompt(
        "$name traced",
        listOf(undo, again, Answer("Keep", onClick = job::keep)),
        about = "${many(job.result?.vias ?: 0, "via")}, ${tenths(job.traced)}, no problems",
    )
}

@Composable
private fun Bounds(job: AutoJob) = PropertyRows {
    val options = job.options
    PropertyRow("Trace") {
        PanelChoice(
            listOf(
                Choice(false, "All nets"),
                Choice(true, "Chosen nets", enabled = job.canBeOfChosen, tip = "Choose nets in the list first"),
            ),
            job.isOfChosen,
            { job.isOfChosen = it },
        )
    }
    PropertyRow("Inside") {
        PanelChoice(listOf(Choice(false, "Whole board"), Choice(true, "An area")), job.isInArea, { job.isInArea = it })
    }
    if (job.isInArea && job.area == null) Text("Draw the area on the board")
    LayersRow(job)
    PropertyRow("Aim for") {
        PanelChoice(
            listOf(
                Choice(AutoRouteOptions.Aim.FEWER_VIAS, "Fewer vias"),
                Choice(AutoRouteOptions.Aim.BALANCED, "Balanced"),
                Choice(AutoRouteOptions.Aim.SHORTER_TRACKS, "Short"),
            ),
            options.aim,
            { job.options = options.copy(aim = it) },
        )
    }
    ViasRow(job)
    MoveSwitch(job)
    PropertyRow("Rules") {
        val rules = job.open.rules
        val groups = rules.facts.netClasses.classes.size + 1
        val own = rules.userRules.size
        Text("${many(groups, "net group")}${if (own > 0) ", $own of your own" else ""}", Modifier.weight(1f))
        IconButton(DittoIcons.OpenInNew, "Open the rules", job::openRules, bare = true)
    }
}

@Composable
private fun LayersRow(job: AutoJob) = PropertyRow("Layers") {
    val copper = job.open.painting.copper
    val all = if (copper.size == 2) "Front and back copper" else "All but those for power"
    SelectField(
        listOf(Option<LayerSet?>(null, all)) + copper.map { Option(LayerSet.of(it), nameOf(it)) },
        job.options.layers,
        { job.options = job.options.copy(layers = it) },
        "Layers",
        Modifier.weight(1f),
    )
}

@Composable
private fun ViasRow(job: AutoJob) = PropertyRow("Vias") {
    SelectField(
        listOf(Option<Int?>(null, "no limit")) + VIAS.map { Option(it, if (it == 0) "none" else "at most $it") },
        job.options.mostVias,
        { job.options = job.options.copy(mostVias = it) },
        "Vias",
        Modifier.weight(1f),
    )
}

private val VIAS = listOf(0, 10, 25, 50, 100, 250)

@Composable
private fun MoveSwitch(job: AutoJob) =
    SwitchRow("May move tracks already there", job.options.movesOld, { job.options = job.options.copy(movesOld = it) })

@Composable
private fun Running(progress: AutoNews?) {
    PropertyRows {
        val stages = AutoRouteStatus.Stage.entries
        val stage = progress?.stage ?: stages.first()
        PropertyRow("Stage") { Text("${stage.words}, ${stage.ordinal + 1} of ${stages.size}") }
        PropertyRow("Lines") { Text(progress?.run { "${wanted - open} of $wanted" } ?: "–") }
        PropertyRow("Vias") { Text("${progress?.vias ?: 0}") }
        PropertyRow("Problems left") { Text("${progress?.faults ?: 0}") }
    }
    ProgressBar(progress?.takeIf { it.wanted > 0 }?.run { (wanted - open).toFloat() / wanted }, Modifier.padding(top = 8.dp))
}

private val AutoRouteStatus.Stage.words
    get() = when (this) {
        AutoRouteStatus.Stage.ROUTING -> "Routing"
        AutoRouteStatus.Stage.REPAIRING -> "Repairing"
        AutoRouteStatus.Stage.FINISHING -> "Finishing"
    }

/** What came of it. The main button is what helps most: to keep it, to go on, or to see what is in the way. */
@Composable
private fun AutoResult(job: AutoJob, outcome: AutoOutcome) {
    val main = when (outcome) {
        AutoOutcome.DONE -> "Keep"
        AutoOutcome.IMPOSSIBLE -> "Show where"
        else -> "Trace again"
    }
    OneOffPanel(
        TITLE,
        when (outcome) {
            AutoOutcome.DONE -> job::keep
            AutoOutcome.IMPOSSIBLE -> ({ job.lookAt(job.missing.first()) })
            else -> job::start
        },
        job::cancel,
        cancel = "Undo",
        main = main,
        icon = PartIcons.AutoTrace,
        aside = { Aside(job, outcome) },
    ) {
        if (outcome == AutoOutcome.DONE) Done(job) else NotDone(job, outcome)
    }
}

@Composable
private fun RowScope.Aside(job: AutoJob, outcome: AutoOutcome) = Row {
    if (outcome == AutoOutcome.DONE) Button("Trace again", job::start, icon = DittoIcons.Refresh) else Button("Keep anyway", job::keep)
}

@Composable
private fun Done(job: AutoJob) = PropertyRows {
    PropertyRow("Show") {
        PanelChoice(listOf(Choice(false, "Traced"), Choice(true, "Before")), job.showsBefore, { job.showsBefore = it })
    }
    PropertyRow("Nets") { Text("${job.connected} of ${job.netCount}") }
    PropertyRow("Vias") { Text(job.viasInWords()) }
    PropertyRow("Tracks") { Text(tenths(job.traced)) }
    PropertyRow("Checked") {
        Icon(DittoIcons.Check, null, size = 14.dp, tint = Ditto.colors.success)
        Text("No problems", Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun NotDone(job: AutoJob, outcome: AutoOutcome) {
    val left = job.netCount - job.connected
    val notConnected = "$left of ${many(job.netCount, "net")} ${if (left == 1) "is" else "are"} not connected."
    val faults = job.result?.faults.orEmpty()
    val (title, about) = when (outcome) {
        AutoOutcome.IMPOSSIBLE ->
            "This cannot be finished as it is" to
                "${job.nameOfNet(
                    job.missing.first().net,
                )} has no way through, wherever the other tracks go. Move a part or change a rule first."
        AutoOutcome.STUCK ->
            "This may be a dead end" to
                "${job.stuckInWords() ?: notConnected} With the other tracks where they are, it may be impossible to connect them."
        AutoOutcome.STOPPED -> "Stopped before the end" to notConnected
        else -> "Every net is connected, ${many(faults.size, "problem")} left" to "The board does not pass its checks yet."
    }
    NoticeBar(title, tone = if (outcome == AutoOutcome.IMPOSSIBLE) Tone.Failed else Tone.Warning, about = about, inPanel = true)
    if (outcome == AutoOutcome.FAULTS) {
        Section("Problems") {
            val board = job.known.view.board
            ItemList(
                faults.mapIndexed { i, fault ->
                    ListItem(i, fault.check.words, about = fault.where(board), picture = { LevelIcon(fault.severity == Severity.ERROR) })
                },
                null,
                {},
            )
        }
        return
    }
    Section("Not connected") {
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
    if (outcome != AutoOutcome.IMPOSSIBLE) {
        Section("Trace again with") {
            PropertyRows {
                LayersRow(job)
                ViasRow(job)
                MoveSwitch(job)
            }
        }
    }
}

/** How many vias were put in, and how many there are now where some were there before. */
private fun AutoJob.viasInWords(): String {
    val new = result?.vias ?: 0
    val all = known.view.board.all<Via>().size
    return if (all == new) "$new" else "$new new, $all total"
}

private fun AutoJob.stuckInWords(): String? = stuck?.let { "${nameOfNet(it)} found no way through." }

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
