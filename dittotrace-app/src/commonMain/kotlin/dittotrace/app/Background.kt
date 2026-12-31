package dittotrace.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext

/**
 * The threads of [Dispatchers.Default], for all work beside the window. In a native program such a thread can keep the last work it was
 * handed for as long as it lives, and with it a whole design that is long closed. So they are only handed a shell, which is empty once
 * the work begins.
 */
internal object Background : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) = Dispatchers.Default.dispatch(context, Shell(block))

    private class Shell(private var work: Runnable?) : Runnable {
        override fun run() {
            val now = work
            work = null
            now?.run()
        }
    }
}
