package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.EmptyState
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.Overlays

/** What ditto3D-renderer is to draw. */
internal class Picture(val frame: Frame, val overlays: Overlays)

/** Whether a picture lies over another one, which the page has to know: it draws both behind all else. */
internal val LocalIsOverPicture = staticCompositionLocalOf { false }

/** Shows [picture] in all of [modifier]'s place, at whatever size it is drawn, or says why this computer can't. */
@Composable
internal expect fun RenderedPicture(picture: Picture, modifier: Modifier)

@Composable
internal fun NothingDrawn(problem: String, modifier: Modifier) =
    Box(modifier, Alignment.Center) { EmptyState("This can’t be drawn on this computer: $problem") }
