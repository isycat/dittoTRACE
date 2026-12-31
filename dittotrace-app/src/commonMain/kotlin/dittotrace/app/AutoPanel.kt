package dittotrace.app

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.ProgressBar
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import dittotrace.autorouting.AutoRouteOptions
import dittotrace.autorouting.AutoRouteStatus
import dittotrace.model.LayerSet

/** The bounds that nets are traced by themselves within, and then how far that is. */
@Composable
internal fun AutoPanel(job: AutoJob) {
    when {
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

@Composable
private fun Bounds(job: AutoJob) = PropertyRows {
    val options = job.options
    PropertyRow("Trace") {
        PanelChoice(
            listOf(
                Choice(false, "All nets"),
                Choice(true, "Selected nets", enabled = job.canBeOfChosen, tip = "Select nets in the list first"),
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
internal fun LayersRow(job: AutoJob) = PropertyRow("Layers") {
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
internal fun ViasRow(job: AutoJob) = PropertyRow("Vias") {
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
internal fun MoveSwitch(job: AutoJob) =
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
