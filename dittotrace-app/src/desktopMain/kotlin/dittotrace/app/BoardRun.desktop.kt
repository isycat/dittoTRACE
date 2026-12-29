package dittotrace.app

import dittotrace.board.checks.BoardReport
import dittotrace.work.Progress
import dittotrace.work.StopSign

/** How much of the time goes into the filling itself. The rest makes the triangles that are drawn. */
private const val FILLING = 0.7

internal actual suspend fun fillBeside(open: OpenBoard, stop: StopSign, progress: Progress): OpenBoard? =
    open.filled(stop) { progress.report(FILLING * it) }?.withAreasReady()

internal actual suspend fun checkBeside(open: OpenBoard, before: BoardReport?, stop: StopSign, progress: Progress): BoardReport =
    checkHere(open, before, stop, progress)
