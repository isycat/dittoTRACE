@file:Suppress("UnusedParameter") // What JavaScript takes is not seen as used.

package dittotrace.app

import dittotrace.autorouting.AutoRouteOptions
import dittotrace.autorouting.AutoRouteResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toByteArray
import org.khronos.webgl.toInt8Array
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js
import kotlin.time.Duration.Companion.milliseconds

internal external interface Worker : JsAny {
    fun terminate()
}

/** What page and worker send each other: what [kind] of words there are in [text], and a design where one goes with them. */
internal external interface Mail : JsAny {
    val kind: String
    val text: String
    val design: Int8Array?
}

internal const val READY = "ready"
private const val ORDER = "order"
private const val FINISH = "finish"
private const val NEWS = "news"
private const val END = "end"
internal const val FAILED = "failed"

/** Another one of this program, which finds itself without a window and then works for this one. */
internal fun newWorker(hear: (Mail) -> Unit, fail: (String) -> Unit): Worker = js(
    """{
    const worker = new Worker(new URL('./dittotrace.mjs', document.baseURI), { type: 'module' });
    worker.onmessage = event => hear(event.data);
    worker.onerror = event => fail(String(event.message));
    return worker;
}""",
)

internal fun send(worker: Worker, kind: String, text: String, design: Int8Array): Unit =
    js("worker.postMessage({ kind, text, design }, [design.buffer])")

internal fun answer(kind: String, text: String, design: Int8Array?): Unit =
    js("self.postMessage({ kind, text, design }, design ? [design.buffer] : [])")

private fun listen(hear: (Mail) -> Unit): Unit = js("{ self.onmessage = event => hear(event.data); }")

/** Whether this runs beside a page, to trace nets for it. */
fun isTraceWorker(): Boolean = js("typeof document === 'undefined'")

/** Waits for a board to trace, fill or check, and tells the page that asked how far it is. The page ends this worker when it has what it wants. */
fun runTraceWorker() {
    listen { mail ->
        if (isBoardWork(mail)) {
            orFail { workOnBoard(mail) }
        } else {
            traceFor(mail.text, checkNotNull(mail.design).toByteArray(), isLast = mail.kind == FINISH)
        }
    }
    answer(READY, "", null)
}

/** Does what [order] says to a [design]. One that [isLast] has all the tracks it will get, and only what is open and wrong is told. */
private fun traceFor(order: String, design: ByteArray, isLast: Boolean) = orFail {
    val (open, options) = AutoWire.readOrder(order, design)
    val reporter = AutoReporter(open)
    val end = traceHere(open, options, { isLast }) { status ->
        val soFar = open.with(open.rules.after(status.board))
        answer(NEWS, AutoWire.news(reporter.news(status), open), soFar.project.toFile().toInt8Array())
    }
    answer(END, AutoWire.end(end), end.after.project.toFile().toInt8Array())
}

/** Does [work], and tells the page where that fails. */
private fun orFail(work: () -> Unit) = try {
    work()
} catch (@Suppress("TooGenericExceptionCaught") error: Throwable) {
    // The page has to hear of it, whatever it is, or it would wait for ever.
    answer(FAILED, error.toString(), null)
}

/** A worker that is busy hears nothing, so when it is stopped another one goes on from what it told last. */
internal actual suspend fun traceBeside(
    open: OpenBoard,
    options: AutoRouteOptions,
    isStopped: () -> Boolean,
    hear: (AutoNews) -> Unit,
): AutoEnd {
    val order = AutoWire.order(open, options)
    var last: AutoNews? = null
    var design = open.project.toFile()
    val whole = ask(open, ORDER to order, design, isStopped) { news, soFar ->
        last = news
        design = soFar
        hear(news)
    }
    if (whole != null) return whole
    val end = checkNotNull(ask(open, FINISH to order, design, { false }) { _, _ -> })
    val news = last ?: return end
    return AutoEnd(end.after, end.result.run { AutoRouteResult(board, news.wanted, this.open, news.vias, faults) })
}

/** Has a new worker do what an order for [open] says, after its kind, to a [design]. Null where it [isStopped] before it is done. */
private suspend fun ask(
    open: OpenBoard,
    order: Pair<String, String>,
    design: ByteArray,
    isStopped: () -> Boolean,
    hear: (AutoNews, ByteArray) -> Unit,
): AutoEnd? {
    val mails = Channel<Mail>(Channel.UNLIMITED)
    val worker = newWorker({ mails.trySend(it) }, { mails.close(IllegalStateException(it)) })
    try {
        while (!isStopped()) {
            val mail = withTimeoutOrNull(PAUSE) { mails.receive() } ?: continue
            when (mail.kind) {
                READY -> send(worker, order.first, order.second, design.toInt8Array())
                NEWS -> hear(AutoWire.readNews(mail.text, open), checkNotNull(mail.design).toByteArray())
                END -> return AutoWire.readEnd(mail.text, checkNotNull(mail.design).toByteArray())
                else -> error(mail.text)
            }
        }
        return null
    } finally {
        worker.terminate()
    }
}

/** How often it looks whether it is to stop. */
internal val PAUSE = 100.milliseconds
