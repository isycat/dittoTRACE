package dittotrace.app

import dittotrace.autorouting.AutoRouteOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal actual suspend fun traceBeside(
    open: OpenBoard,
    options: AutoRouteOptions,
    isStopped: () -> Boolean,
    hear: (AutoNews) -> Unit,
): AutoEnd = withContext(Dispatchers.Default) {
    traceHere(open, options, isStopped) { hear(it.newsSince(open.view.board)) }
}
