package dittotrace.app

import dittotrace.autorouting.AutoRouteOptions
import dittotrace.autorouting.AutoRouteStatus
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal actual suspend fun traceBeside(
    open: OpenBoard,
    options: AutoRouteOptions,
    isStopped: () -> Boolean,
    hear: (AutoNews) -> Unit,
): AutoEnd = withContext(Background) {
    // What it tells is looked at beside it, so that it doesn't wait for that. Of what came meanwhile only the last counts.
    val told = Channel<AutoRouteStatus>(Channel.CONFLATED)
    launch {
        val reporter = AutoReporter(open)
        for (status in told) hear(reporter.news(status))
    }
    try {
        // The router waits for nothing, so it has to be told too when nobody wants it any more, as when the design is closed.
        traceHere(open, options, { !isActive || isStopped() }) { told.trySend(it) }
    } finally {
        told.close()
    }
}
