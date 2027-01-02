package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.isycat.compose.ditto.PanelSpec
import dittotrace.autorouting.AutoRouteOptions
import dittotrace.autorouting.AutoRouteResult
import dittotrace.autorouting.OpenJoint
import dittotrace.board.checks.Violation
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.concurrent.Volatile

/** What came of a run: how good it is, which decides what is said and offered. */
internal enum class AutoOutcome { DONE, FAULTS, STOPPED, STUCK, IMPOSSIBLE }

/** Traces the nets of [open] by itself: first its bounds are set, then it runs, and then what came of it is kept or not. */
internal class AutoJob(private val document: DesignDocument, val open: OpenBoard, private val chosen: Set<Int>) : BoardJob {
    /** Whether only the nets that were chosen are traced. */
    var isOfChosen: Boolean by mutableStateOf(chosen.isNotEmpty())
    val canBeOfChosen: Boolean get() = chosen.isNotEmpty()

    /** Whether only an area is traced, which is drawn on the board. */
    var isInArea: Boolean by mutableStateOf(false)
    var area: Pair<Point, Point>? by mutableStateOf(null)
        private set
    var options: AutoRouteOptions by mutableStateOf(AutoRouteOptions())

    /** How far the run is, or null while there is none. */
    var progress: AutoNews? by mutableStateOf(null)
        private set
    var result: AutoRouteResult? by mutableStateOf(null)
        private set
    private var after: OpenBoard? by mutableStateOf(null)

    /** What is wrong with the board after the run, or null where that is not known. */
    var checked: Checked? = null
        private set
    private val check = AutoCheck(document, open) { brake.isPulled }

    /** The problems that are left after the run: all of the board, or else those that the run told of. */
    val problems: List<Violation> get() = checked?.all.orEmpty().ifEmpty { result?.faults.orEmpty() }

    /** Whether the board is shown as it was before. */
    var showsBefore: Boolean by mutableStateOf(false)
    private var run: Int by mutableStateOf(0)
    private val brake = Brake()

    val isRunning: Boolean get() = run > 0 && result == null

    /** Whether it was stopped, and only what is left open is still looked through. */
    var isStopping: Boolean by mutableStateOf(false)
        private set

    /** Whether the design has the traced board, as one step that can be undone. */
    private var isLaid: Boolean by mutableStateOf(false)
    override val shown: OpenBoard? get() = if (showsBefore) open else after.takeIf { !isLaid }
    override val asks: Question? get() = questionOf(this)
    override val isInTheWay: Boolean get() = asks == null || shown != null

    private val nets: Set<Int> get() = open.nets.nets.filter {
        !it.isWhole && (!isOfChosen || it.net in chosen)
    }.mapTo(HashSet()) { it.net }

    /** The nets there are to trace. */
    val netsToTrace: Set<Int> get() = nets
    val netCount: Int get() = nets.size
    val lineCount: Int get() = nets.sumOf { open.nets[it]?.missing ?: 0 }
    val connected: Int get() = netCount - (result?.open?.distinctBy { it.net }?.size ?: 0)

    /** How long all tracks are that the run made. */
    val traced: Double get() = after?.view?.board?.tracedSince(open.view.board) ?: 0.0

    /** The board that what came of the run is about. */
    val known: OpenBoard get() = after ?: open

    /** What is laid so far, while it runs. */
    val copper: NewCopper get() = progress?.copper.takeIf { isRunning } ?: NewCopper.NONE

    /** What is still to be routed by now, or null where no run is under way that has told it. */
    val left: StillToRoute? get() = progress?.left.takeIf { isRunning }

    val outcome: AutoOutcome?
        get() = result?.run {
            when {
                isKnownImpossible -> AutoOutcome.IMPOSSIBLE
                open.any { it.reason == OpenJoint.Reason.STOPPED } -> AutoOutcome.STOPPED
                open.isNotEmpty() -> AutoOutcome.STUCK
                isComplete -> AutoOutcome.DONE
                else -> AutoOutcome.FAULTS
            }
        }

    /** Whether what came of chosen nets is told in one line, with no panels beside it. */
    val isShort: Boolean
        get() = isOfChosen && (outcome == AutoOutcome.DONE || (outcome == AutoOutcome.STUCK && stuck != null))

    /** The one net that found no way, or null where that is none or several. */
    val stuck: Int? get() = missing.map { it.net }.distinct().singleOrNull()

    /** The connections that could not be made, those that never can first. */
    val missing: List<OpenJoint> get() = result?.open.orEmpty().sortedByDescending { it.reason == OpenJoint.Reason.IMPOSSIBLE }

    fun start() {
        takeBack()
        result = null
        after = null
        progress = null
        checked = null
        showsBefore = false
        brake.isPulled = false
        isStopping = false
        run++
    }

    /** Ends the run with what is there so far. */
    fun stop() {
        brake.isPulled = true
        isStopping = true
    }

    override suspend fun work() = snapshotFlow { run }.collectLatest { run ->
        // This begins anew when the tab comes back to the front. A run that is done by then isn't done again.
        if (run == 0 || result != null) return@collectLatest
        // The panel says that it runs before a design is packed for the worker of a page.
        delay(FIRST_FRAME)
        val wanted = options.copy(
            nets = nets.takeIf {
                isOfChosen
            },
            area = area?.takeIf { isInArea }?.let { Box.ofCorners(it.first, it.second) },
        )
        val end = coroutineScope {
            val before = async { check.lookBefore() }
            val end = traceBeside(open, wanted, { brake.isPulled }) { if (!brake.isPulled) progress = it }
            // Of what is not connected something else is told than the problems.
            if (end.result.open.isEmpty()) {
                before.await()
                checked = check.lookAt(end.after)
            } else {
                before.cancel()
            }
            end
        }
        after = end.after
        if (document.tools.job === this) lay(end.after)
        result = end.result
    }

    /** Gives the design the [traced] board. So whatever is done next goes on from there, and one step back takes the tracks away. */
    private fun lay(traced: OpenBoard) {
        if (traced.view.board === open.view.board || document.board?.isLocked == true) return
        document.tools.jobs.changeFor { document.change("Auto trace", traced) }
        document.tools.choice.keepIn(traced.view.board)
        isLaid = true
    }

    /** Takes the traced board back out of the design, from where Redo brings it again. */
    private fun takeBack() {
        if (!isLaid) return
        document.tools.jobs.changeFor { document.undo.undo() }
        isLaid = false
    }

    fun keep() {
        if (!isLaid && after.let { it != null && it.view.board !== open.view.board }) document.tools.choice.refuseLocked()
        if (isLaid) document.tools.choice.choose(emptySet())
        document.tools.jobs.leave(this)
    }

    fun undo() {
        takeBack()
        cancel()
    }

    override fun cancel() {
        stop()
        document.tools.jobs.leave(this)
    }

    fun openRules() = document.showRules()

    fun drawArea(from: Point, to: Point) {
        area = from to to
    }

    /** Whether the main button draws the area now. */
    val takesArea: Boolean get() = isInArea && run == 0

    fun lookAt(joint: OpenJoint) =
        document.sight.lookAt(Point((joint.from.at.x + joint.to.at.x) / 2, (joint.from.at.y + joint.to.at.y) / 2))

    override val status: List<String> get() = listOf(inWords(this))

    @Composable
    override fun Panel() = AutoPanel(this)

    override fun panels(): List<PanelSpec> = autoPanels(this, document.sight)

    /** Asked from the threads that trace. */
    private class Brake {
        @Volatile
        var isPulled = false
    }

    private companion object {
        const val FIRST_FRAME = 60L
    }
}

/** What the status text says while and after nets are traced. */
private fun inWords(job: AutoJob): String {
    val nets = many(job.netCount, "net")
    val left = job.netCount - job.connected
    val progress = job.progress
    return when (job.outcome) {
        null -> when {
            !job.isRunning -> "$nets, ${many(job.lineCount, "line")} left to route"
            job.isStopping -> "Stopping"
            progress == null -> "Auto tracing"
            else -> "Auto tracing · ${progress.wanted - progress.open} of ${progress.wanted} lines"
        }
        AutoOutcome.DONE -> if (job.netCount == 1) "$nets traced" else "All $nets traced"
        AutoOutcome.FAULTS -> "All $nets connected · ${many(job.problems.size, "problem")}"
        AutoOutcome.STOPPED -> "Stopped · ${many(left, "net")} not connected"
        AutoOutcome.STUCK -> "Possible dead end · ${many(left, "net")} not connected"
        AutoOutcome.IMPOSSIBLE -> "${job.nameOfNet(job.missing.first().net)} cannot be connected as it is"
    }
}

internal fun AutoJob.nameOfNet(net: Int): String = known.view.board.nets.name(net).removePrefix("/")

internal fun many(count: Int, name: String): String = "$count $name${if (count == 1) "" else "s"}"
