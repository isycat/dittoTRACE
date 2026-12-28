package dittotrace.app

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.Overlays

/** In a page the renderer draws only onto a canvas of the page's own, from which nothing brings the picture into the window yet. */
internal actual class BoardPictures actual constructor() : AutoCloseable {
    actual val problem: String? get() = "the view is not built for browsers yet"

    actual fun draw(frame: Frame, overlays: Overlays): ImageBitmap? = null

    actual override fun close() = Unit
}
