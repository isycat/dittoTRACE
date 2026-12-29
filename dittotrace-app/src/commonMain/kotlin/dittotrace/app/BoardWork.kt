package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.Progress
import com.isycat.compose.ditto.Status
import com.isycat.compose.ditto.StatusBubble
import dittotrace.board.Zone
import dittotrace.board.checks.BoardReport
import dittotrace.board.checks.CheckStage
import dittotrace.work.StopSign
import dittotrace.work.Stopped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import dittotrace.work.Progress as WorkProgress

/** Long work on a board that a person can see the progress of, and stop. */
internal class BoardWork(
    private val title: String,
    private val stoppedTitle: String,
    private val again: String,
    private val icon: () -> ImageVector,
) {
    /** How much is done, from 0 to 1, or null while nothing is under way. */
    var done: Double? by mutableStateOf(null)
        private set

    /** Whether a person stopped it. That holds until it is asked for again. */
    var isStopped: Boolean by mutableStateOf(false)
        private set

    /** Whether it has taken so long that one wants to know. */
    private var isLong: Boolean by mutableStateOf(false)

    @Volatile
    private var isUnwanted = false
    private var reached = 0.0

    /** What [work] gives, done beside the window, or null where it was stopped. */
    suspend fun <T : Any> run(work: suspend (StopSign, WorkProgress) -> T?): T? {
        if (isStopped) return null
        isUnwanted = false
        reached = 0.0
        done = 0.0
        try {
            return withContext(Dispatchers.Default) {
                try {
                    // Several threads report at once, so one that is late may say less.
                    work({ isUnwanted || !isActive }) { now -> if (now > reached) done = now.also { reached = it } }
                } catch (_: Stopped) {
                    null
                }
            }
        } finally {
            done = null
            if (isUnwanted) isStopped = true
        }
    }

    fun stop() {
        isUnwanted = true
    }

    /** How often it was asked for again. */
    var asked: Int by mutableIntStateOf(0)
        private set

    /** Has the work done again. */
    fun again() {
        isStopped = false
        isClosed = false
        asked++
    }

    /** Whether the person has read that it was stopped. */
    private var isClosed: Boolean by mutableStateOf(false)

    /** Whether [Told] has something to say. */
    val isTelling: Boolean get() = (isStopped && !isClosed) || (isLong && done != null)

    /** Tells how far it is, by what [about] says of that, or that it was stopped and what is [missing] then. */
    @Composable
    fun Told(modifier: Modifier, about: (Double) -> String, missing: (Double) -> String, onAgain: () -> Unit = ::again) {
        val isRunning = done != null
        LaunchedEffect(isRunning) {
            isLong = false
            if (isRunning) delay(SOON)
            isLong = isRunning
        }
        if (!isTelling) return
        val now = done
        if (now != null) {
            NoticeBar(
                title,
                modifier,
                about = about(now),
                actions = listOf(NoticeAction("Stop", onClick = ::stop)),
                progress = Progress(now.toFloat()),
                icon = icon(),
            )
        } else {
            NoticeBar(
                stoppedTitle,
                modifier,
                about = missing(reached),
                actions = listOf(NoticeAction(again, onClick = onAgain)),
                onClose = { isClosed = true },
                icon = icon(),
            )
        }
    }

    private companion object {
        /** Work that is done by then, in milliseconds, is not told of. */
        const val SOON = 700L
    }
}

/** How far copper is filled and the board is checked, one at a time. */
@Composable
internal fun WorkTold(document: DesignDocument, modifier: Modifier) {
    val filling = document.filling
    filling.Told(
        modifier,
        about = { document.openBoard?.pouredInWords().orEmpty() },
        missing = { "Copper areas are drawn as they were" },
    )
    if (filling.isTelling) return
    document.problems.work.Told(
        modifier,
        about = { BoardReport.stageAt(it).text },
        missing = { at ->
            val left = CheckStage.entries.drop(BoardReport.stageAt(at).ordinal).joinToString { it.text.replaceFirstChar(Char::lowercase) }
            "${left.replaceFirstChar(Char::uppercase)} were not checked"
        },
        onAgain = document.problems::check,
    )
}

/** Says over the tools at the bottom that a check found nothing. */
@Composable
internal fun NoProblems(problems: BoardProblems, modifier: Modifier) {
    val status = remember { Status() }
    if (problems.isNewsThatClean) {
        LaunchedEffect(problems.asked) {
            status.say("No problems")
            problems.isNewsThatClean = false
        }
    }
    StatusBubble(status, modifier) {}
}

/** The layers that have copper areas, as `4 areas on 2 layers`, or nothing where there are none. */
private fun OpenBoard.pouredInWords(): String {
    val areas = view.board.all<Zone>().filter { it.isPoured }
    if (areas.isEmpty()) return ""
    val layers = areas.flatMapTo(HashSet()) { area -> painting.copper.filter { it in area.layers } }
    return "${many(areas.size, "area")} on ${many(layers.size, "layer")}"
}
