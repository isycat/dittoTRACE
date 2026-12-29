package dittotrace.app

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoardWorkTest {
    private val document = SmallDesign.document(SmallDesign.pair())
        .also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }

    @Test
    fun stoppedWorkGivesNothingUntilItIsAskedForAgain() = runTest {
        val work = document.filling
        val outcome = work.run { stop, progress ->
            progress.report(0.5)
            work.stop()
            stop.check()
            "done"
        }
        assertNull(outcome)
        assertTrue(work.isStopped && work.done == null)
        assertNull(work.run { _, _ -> "done" }, "An edit doesn't begin it anew")
        work.again()
        assertEquals("done", work.run { _, _ -> "done" })
    }

    @Test
    fun aCheckHasStoppedCopperFilled() = runTest {
        document.filling.run { stop, _ -> document.filling.stop().also { stop.check() } }
        assertTrue(document.filling.isStopped)
        document.problems.check()
        assertTrue(!document.filling.isStopped)
    }
}
