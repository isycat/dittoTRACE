package dittotrace.app

import dittotrace.autorouting.AutoRouteOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Work that nobody waits for any more, as when the design is closed, ends by itself. */
class EndedWorkTest {
    private val document = SmallDesign.document(SmallDesign.pair())
    private val open = OpenBoard.of(document.project, checkNotNull(document.board))

    @Test
    fun anAutoTraceEnds() = runBlocking {
        val begun = CompletableDeferred<Unit>()
        val askedAfter = AtomicInteger()
        var isEnded: () -> Boolean = { false }
        val trace = launch(Background) {
            traceBeside(open, AutoRouteOptions(), isStopped = {
                if (isEnded()) askedAfter.incrementAndGet()
                begun.complete(Unit)
                while (!isEnded()) Thread.sleep(1)
                false
            }) {}
        }
        isEnded = { trace.isCancelled }
        withTimeout(LONGEST) {
            begun.await()
            trace.cancelAndJoin()
        }
        assertEquals(0, askedAfter.get(), "It went on tracing")
    }

    @Test
    fun aCheckOrAFillingEnds() = runBlocking {
        val begun = CompletableDeferred<Unit>()
        val work = launch {
            document.filling.run { stop, _ ->
                begun.complete(Unit)
                while (true) {
                    stop.check()
                    Thread.sleep(1)
                }
            }
        }
        withTimeout(LONGEST) {
            begun.await()
            work.cancelAndJoin()
        }
        assertTrue(!document.filling.isStopped, "Nobody pressed Stop")
    }

    @Test
    fun whatAJobWorksOutEnds() = runBlocking {
        val begun = CompletableDeferred<Unit>()
        val work = launch {
            beside { stop ->
                begun.complete(Unit)
                while (true) {
                    stop.check()
                    Thread.sleep(1)
                }
            }
        }
        withTimeout(LONGEST) {
            begun.await()
            work.cancelAndJoin()
        }
        assertTrue(work.isCancelled)
    }

    private companion object {
        val LONGEST = 30.seconds
    }
}
