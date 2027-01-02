package dittotrace.app

import dittotrace.work.StopSign
import dittotrace.work.Stopped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * What [work] gives, done beside the window. The sign it gets goes up once nobody waits for it any more, as when the design is closed:
 * nothing else ends work that doesn't wait for anything itself.
 */
internal suspend fun <T> beside(work: (StopSign) -> T): T = withContext(Background) {
    try {
        work(StopSign { !isActive })
    } catch (stopped: Stopped) {
        throw CancellationException("Nobody waits for it", stopped)
    }
}
