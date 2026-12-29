package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.checks.BoardReport
import dittotrace.board.checks.BoardSurroundings
import dittotrace.board.checks.Violation
import dittotrace.board.fixes.BoardFixes
import dittotrace.board.fixes.Fix
import dittotrace.board.project.exclusions
import dittotrace.board.project.withExclusions
import dittotrace.model.Severity
import dittotrace.project.boardSettings
import dittotrace.project.withBoardSettings
import dittotrace.work.StopSign
import dittotrace.work.Stopped
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** What the checks find on the board of [document]. After the first check that is asked for they look again at each edit. */
internal class BoardProblems(private val document: DesignDocument) {
    private var report: BoardReport? by mutableStateOf(null)

    /** The libraries as they were when the check was last asked for, and how often it was asked for by then. */
    private var libraries = KnownFootprints(emptyMap())
    private var readFor = 0

    /** How often a check was asked for. None is done before that. */
    var asked: Int by mutableStateOf(0)
        private set

    /** The check that is under way, as far as it is. */
    val work = BoardWork("Checking the board", "The check was stopped", "Check again") { TraceIcons.Rules }

    val isChecking: Boolean get() = work.done != null

    /** The errors and then the warnings that nobody has allowed. */
    val all: List<Violation> get() = known
    private var known: List<Violation> by mutableStateOf(emptyList())

    /** Whether the board was checked and nothing was found. */
    val isClean: Boolean get() = report != null && known.isEmpty()

    /** Whether a check that the person asked for has just found nothing, until that was told. */
    var isNewsThatClean: Boolean by mutableStateOf(false)
    private var toldOf = 0

    val errors: Int get() = known.count { it.severity == Severity.ERROR }

    /** The one that is looked at. */
    var chosen: Violation? by mutableStateOf(null)
        private set

    /** What would be rid of the [chosen] one, once that is found. */
    var fix: Fix? by mutableStateOf(null)
        private set

    fun check() {
        report = null
        // Copper that was stopped from being filled is needed now.
        if (document.filling.isStopped) document.filling.again()
        work.again()
        asked++
    }

    /** Checks [open] as far as it is another board than the one that was checked last. */
    suspend fun checkOn(open: OpenBoard) {
        // Areas that still have the copper of before would be at fault.
        if (asked == 0 || !open.project.hasCopper(open.board)) return
        if (readFor != asked) {
            document.shelf.take(open.project)
            libraries = KnownFootprints(document.shelf.newest.footprints)
            readFor = asked
        }
        val before = report
        val around = BoardSurroundings(libraries = libraries)
        val found = work.run { stop, progress ->
            checkBeside(open, around, before, stop, progress)
        } ?: return
        report = found
        known = withContext(Dispatchers.Default) {
            found.violations.filter { !it.isExcluded && it.severity in SHOWN && !libraries.lacksLibraryOf(it, open.view.board) }
                .sortedByDescending { it.severity == Severity.ERROR }
        }
        isNewsThatClean = asked > toldOf && known.isEmpty()
        toldOf = asked
        chosen = chosen?.let { old -> known.find { it.isLike(old) } }
    }

    suspend fun findFix() {
        fix = null
        val report = report ?: return
        val wanted = chosen ?: return
        fix = off { stop -> BoardFixes(report, stop).of(wanted).firstOrNull() }
    }

    /** Looks at [violation], where it is on the board. */
    fun choose(violation: Violation?) {
        chosen = violation
        fix = null
        violation?.let { document.sight.lookAt(it.at) }
    }

    /** Does what was found to be rid of the chosen problem. */
    fun mend() {
        val wanted = fix ?: return
        document.tools.choice.keep(wanted.kind.text, wanted.board)
    }

    /** Leaves the chosen problem be, which the project remembers. */
    fun allow() {
        val open = document.openBoard ?: return
        val wanted = chosen ?: return
        val settings = open.project.boardSettings(open.board)
        document.change(
            "Allow this one",
            open.project.withBoardSettings(open.board, settings.withExclusions(exclusions(settings) + wanted.toExclusion())),
        )
        known = known - wanted
        chosen = null
    }

    private fun Violation.isLike(other: Violation) = check == other.check && ids == other.ids && layer == other.layer

    /** The outcome of long [work] beside the window, or null where it is no longer wanted. */
    private suspend fun <T : Any> off(work: CoroutineScope.(StopSign) -> T?): T? = withContext(Dispatchers.Default) {
        try {
            work(StopSign { !isActive })
        } catch (_: Stopped) {
            null
        }
    }

    private companion object {
        val SHOWN = setOf(Severity.ERROR, Severity.WARNING)
    }
}
