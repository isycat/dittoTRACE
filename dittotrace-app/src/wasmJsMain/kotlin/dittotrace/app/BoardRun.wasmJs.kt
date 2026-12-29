package dittotrace.app

import dittotrace.board.Zone
import dittotrace.board.checks.BoardReport
import dittotrace.board.checks.BoardSurroundings
import dittotrace.board.zones.ZoneFiller
import dittotrace.work.Progress
import dittotrace.work.StopSign
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import org.khronos.webgl.toByteArray
import org.khronos.webgl.toInt8Array
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private const val FILL = "fill"
private const val CHECK = "check"
private const val DONE = "done"

/** How much of the work is done, from 0 to 1. */
private const val SO_FAR = "so far"

private val FILLING = Habit()
private val CHECKING = Habit()

internal actual suspend fun fillBeside(open: OpenBoard, stop: StopSign, progress: Progress): OpenBoard? {
    val hasAreas = open.view.board.all<Zone>().any { it.isPoured }
    if (open.project.hasCopper(open.board)) return null
    if (!hasAreas || open.board.isLocked) return open.filled(stop, progress)
    return FILLING.run(
        open,
        here = { checkNotNull(open.filled(stop, progress)) },
        beside = { BoardWire.readCopper(open, checkNotNull(Helper.ask(FILL, open, stop, progress).design).toByteArray()) },
    )
}

internal actual suspend fun checkBeside(
    open: OpenBoard,
    around: BoardSurroundings,
    before: BoardReport?,
    stop: StopSign,
    progress: Progress,
): BoardReport {
    // After an edit there is little to look at.
    if (open.board.isLocked || before?.isKnownFor(open.rules) == true) return checkHere(open, around, before, stop, progress)
    return CHECKING.run(
        open,
        here = { checkHere(open, around, before, stop, progress) },
        // The worker has no libraries, so footprints are compared with theirs here.
        beside = { BoardReport.read(open.rules, Helper.ask(CHECK, open, stop, progress).text).after(open.rules, surroundings = around) },
    )
}

/** Does what a page asked for in [mail]. */
internal fun workOnBoard(mail: Mail) {
    val open = BoardWire.readOrder(mail.text, checkNotNull(mail.design).toByteArray())
    val progress = Progress { answer(SO_FAR, it.toString(), null) }
    if (mail.kind == FILL) {
        answer(DONE, "", BoardWire.copper(ZoneFiller(open.rules, progress = progress).fill().board).toInt8Array())
    } else {
        answer(DONE, checkHere(open, BoardSurroundings(), null, StopSign.NEVER, progress).toText(), null)
    }
}

internal fun isBoardWork(mail: Mail): Boolean = mail.kind == FILL || mail.kind == CHECK

/** How long one kind of work takes on boards, which says whether to do it here: to send a small one away takes longer than to do it. */
private class Habit {
    private var last: Duration = Duration.INFINITE
    private var count = 1

    suspend fun <T> run(open: OpenBoard, here: () -> T, beside: suspend () -> T): T {
        val items = open.view.board.items.size
        val isShort = last * (items.toDouble() / count) < SHORT
        val start = TimeSource.Monotonic.markNow()
        val outcome = if (isShort) {
            here()
        } else {
            try {
                beside()
            } catch (failure: WorkerFailure) {
                // Where no worker can run, the work has to be done all the same.
                println(failure.message)
                here()
            }
        }
        last = start.elapsedNow()
        count = maxOf(items, 1)
        return outcome
    }

    private companion object {
        /** So long nobody sees that the page stands still. */
        val SHORT = 150.milliseconds
    }
}

private class WorkerFailure(message: String) : RuntimeException(message)

/** The worker that fills and checks, which stays for the next time, as it takes a while to start. One that is stopped is ended. */
private object Helper {
    private class Idle(val worker: Worker, val mails: Channel<Mail>)

    private var idle: Idle? = null

    private suspend fun start(): Idle {
        val mails = Channel<Mail>(Channel.UNLIMITED)
        val worker = newWorker({ mails.trySend(it) }, { mails.close(WorkerFailure(it)) })
        try {
            if (mails.receive().kind != READY) throw WorkerFailure("The worker did not start")
        } catch (failure: CancellationException) {
            worker.terminate()
            throw failure
        }
        return Idle(worker, mails)
    }

    /** What came of the work of this [kind] on [open]. */
    suspend fun ask(kind: String, open: OpenBoard, stop: StopSign, progress: Progress): Mail {
        val own = idle?.also { idle = null } ?: start()
        var isDone = false
        try {
            stop.check()
            send(own.worker, kind, open.board.file, BoardWire.order(open).toInt8Array())
            while (true) {
                val mail = withTimeoutOrNull(PAUSE) { own.mails.receive() }
                stop.check()
                when (mail?.kind) {
                    null -> continue
                    SO_FAR -> progress.report(mail.text.toDouble())
                    DONE -> return mail.also { isDone = true }
                    else -> throw WorkerFailure(mail.text)
                }
            }
        } finally {
            if (isDone && idle == null) idle = own else own.worker.terminate()
        }
    }
}
