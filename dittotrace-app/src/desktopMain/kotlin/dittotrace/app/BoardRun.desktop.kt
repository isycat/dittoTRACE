package dittotrace.app

import dittotrace.board.checks.BoardReport
import dittotrace.work.Progress
import dittotrace.work.StopSign

internal actual suspend fun fillBeside(open: OpenBoard, stop: StopSign, progress: Progress): OpenBoard? = open.filled(stop, progress)

internal actual suspend fun checkBeside(open: OpenBoard, before: BoardReport?, stop: StopSign, progress: Progress): BoardReport =
    checkHere(open, before, stop, progress)
