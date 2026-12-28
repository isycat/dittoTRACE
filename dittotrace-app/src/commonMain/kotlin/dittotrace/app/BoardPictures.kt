package dittotrace.app

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.Overlays

/** Draws frames with ditto3D-renderer into pictures that Compose shows. It is used and closed on one thread. */
internal expect class BoardPictures() : AutoCloseable {
    /** Why nothing can be drawn on this computer, or null where it can. */
    val problem: String?

    fun draw(frame: Frame, overlays: Overlays): ImageBitmap?

    override fun close()
}
