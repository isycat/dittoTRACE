package dittotrace.app

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import platform.posix.usleep
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalNativeApi::class, NativeRuntimeApi::class)
class BackgroundTest {
    private class Design(var changes: Int = 0)

    /** Many short pieces of work at the same time, so that threads are handed some just as they go to sleep. Only then would they keep it. */
    private fun worked(): List<WeakReference<Design>> = runBlocking {
        List(TOGETHER) {
            async(Background) {
                List(PIECES) {
                    val design = Design()
                    withContext(Background + CoroutineName("$it")) { design.changes++ }
                    yield()
                    WeakReference(design)
                }
            }
        }.awaitAll().flatten()
    }

    @Test
    fun threadsKeepNothingOfWhatIsDone() {
        val designs = worked()
        usleep(PAUSE)
        repeat(2) { GC.collect() }
        assertEquals(0, designs.count { it.get() != null })
    }

    private companion object {
        const val TOGETHER = 8
        const val PIECES = 3000
        const val PAUSE = 100_000u
    }
}
