package dittotrace.app

import dittotrace.board.checks.BoardReport
import dittotrace.board.checks.BoardSurroundings
import dittotrace.board.checks.Violation
import dittotrace.board.rules.BoardCheck
import dittotrace.model.Severity
import dittotrace.work.Progress
import dittotrace.work.StopSign
import dittotrace.work.Stopped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** The problems of a whole board after a run, but for what is not connected: those that are [new], and the [old] ones that were there before. */
internal class Checked(val new: List<Violation>, val old: List<Violation>) {
    val all: List<Violation> get() = new + old
}

/** Checks the board of [document] before and after nets are traced on it, as [open] was before. Once it [isStopped] nothing is known. */
internal class AutoCheck(private val document: DesignDocument, private val open: OpenBoard, private val isStopped: () -> Boolean) {
    private var libraries: KnownFootprints? = null
    private var known: Set<Any>? = null

    /** Looks at the board before a run, once for all runs that begin with it. */
    suspend fun lookBefore() {
        if (known == null) known = problemsOf { stop -> fillBeside(open, stop, Progress.NONE) ?: open }?.mapTo(HashSet(), ::keyOf)
    }

    /** What is wrong with the board [after] a run, or null where that or the state before is not known. */
    suspend fun lookAt(after: OpenBoard): Checked? {
        val known = known ?: return null
        val (old, new) = problemsOf { after }?.partition { keyOf(it) in known } ?: return null
        return Checked(new, old)
    }

    private suspend fun problemsOf(board: suspend (StopSign) -> OpenBoard): List<Violation>? = try {
        val shown = libraries ?: run {
            document.shelf.take(open.project)
            KnownFootprints(document.shelf.newest.footprints).also { libraries = it }
        }
        withContext(Dispatchers.Default) {
            val stop = StopSign { isStopped() || !isActive }
            val filled = board(stop)
            checkBeside(filled, BoardSurroundings(libraries = shown), null, stop, Progress.NONE).shown(shown, filled)
                .filter { it.check != BoardCheck.UNCONNECTED }
        }
    } catch (_: Stopped) {
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (@Suppress("TooGenericExceptionCaught") failure: RuntimeException) {
        // The tracks are there all the same, only nothing is said of problems.
        println(failure.message)
        null
    }

    private fun keyOf(problem: Violation): Any = problem.check to problem.ids.toSet()
}

/** The errors and then the warnings of this report on [board] that nobody has allowed. */
internal fun BoardReport.shown(libraries: KnownFootprints, board: OpenBoard): List<Violation> =
    violations.filter { !it.isExcluded && it.severity in SHOWN && !libraries.lacksLibraryOf(it, board.view.board) }
        .sortedByDescending { it.severity == Severity.ERROR }

private val SHOWN = setOf(Severity.ERROR, Severity.WARNING)
