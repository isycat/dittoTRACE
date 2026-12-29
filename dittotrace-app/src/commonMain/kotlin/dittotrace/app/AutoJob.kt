package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dittotrace.autorouting.AutoRouteOptions
import dittotrace.autorouting.AutoRouteResult
import dittotrace.autorouting.AutoRouteStatus
import dittotrace.autorouting.AutoRouter
import dittotrace.autorouting.OpenJoint
import dittotrace.board.Track
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.work.StopSign
import dittotrace.work.Stopped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.math.hypot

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
    var progress: AutoRouteStatus? by mutableStateOf(null)
        private set
    var result: AutoRouteResult? by mutableStateOf(null)
        private set
    private var after: OpenBoard? by mutableStateOf(null)

    /** Whether the board is shown as it was before. */
    var showsBefore: Boolean by mutableStateOf(false)
    private var run: Int by mutableStateOf(0)
    private val brake = Brake()

    val isRunning: Boolean get() = run > 0 && result == null
    override val shown: OpenBoard? get() = after.takeIf { !showsBefore }

    private val nets: Set<Int> get() = open.nets.nets.filter {
        !it.isWhole && (!isOfChosen || it.net in chosen)
    }.mapTo(HashSet()) { it.net }

    /** How many nets there are to trace. */
    val netCount: Int get() = nets.size
    val lineCount: Int get() = nets.sumOf { open.nets[it]?.missing ?: 0 }
    val connected: Int get() = netCount - (result?.open?.distinctBy { it.net }?.size ?: 0)

    /** How long all tracks are that the run made. */
    val traced: Double
        get() {
            val old = open.view.board.items
            var sum = 0.0
            after?.view?.board?.items?.forEach { handle, item ->
                val isNew = item is Track && old.find(handle) !== item
                if (isNew) sum += (item as Track).run { hypot((start.x - end.x).toDouble(), (start.y - end.y).toDouble()) }
            }
            return sum
        }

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

    /** The connections that could not be made, those that never can first. */
    val missing: List<OpenJoint> get() = result?.open.orEmpty().sortedByDescending { it.reason == OpenJoint.Reason.IMPOSSIBLE }

    fun start() {
        result = null
        after = null
        progress = null
        showsBefore = false
        brake.isPulled = false
        run++
    }

    /** Ends the run with what is there so far. */
    fun stop() {
        brake.isPulled = true
    }

    override suspend fun work() = snapshotFlow { run }.collectLatest { run ->
        if (run == 0) return@collectLatest
        // The panel says that it runs before the work takes the only thread there is in a page.
        delay(FIRST_FRAME)
        val wanted = options.copy(
            nets = nets.takeIf {
                isOfChosen
            },
            area = area?.takeIf { isInArea }?.let { Box.ofCorners(it.first, it.second) },
        )
        val made = withContext(Dispatchers.Default) {
            try {
                AutoRouter(open.rules, wanted, StopSign { brake.isPulled }, listener = { progress = it }).run()
            } catch (_: Stopped) {
                null
            }
        }
        if (made == null) {
            this.run = 0
        } else {
            after = open.with(open.rules.after(made.board))
            result = made
        }
    }

    fun keep() {
        result?.let { document.tools.choice.keep("Auto trace", it.board) }
        document.tools.jobs.leave(this)
    }

    override fun cancel() {
        stop()
        document.tools.jobs.leave(this)
    }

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
            progress == null -> "Auto tracing"
            else -> "Auto tracing · ${progress.wanted - progress.open} of ${progress.wanted} lines"
        }
        AutoOutcome.DONE -> "All $nets traced"
        AutoOutcome.FAULTS -> "All $nets connected · ${many(job.result?.faults.orEmpty().size, "problem")}"
        AutoOutcome.STOPPED -> "Stopped · ${many(left, "net")} not connected"
        AutoOutcome.STUCK -> "Possible dead end · ${many(left, "net")} not connected"
        AutoOutcome.IMPOSSIBLE -> "${job.nameOfNet(job.missing.first().net)} cannot be connected as it is"
    }
}

internal fun AutoJob.nameOfNet(net: Int): String = open.view.board.nets.name(net).removePrefix("/")

internal fun many(count: Int, name: String): String = "$count $name${if (count == 1) "" else "s"}"
