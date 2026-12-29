package dittotrace.app

import androidx.compose.ui.graphics.ImageBitmap

/** Draws frames with ditto3D-renderer into pictures that Compose shows. It is used and closed on one thread. */
internal expect class BoardPictures() : AutoCloseable {
    /** Why nothing can be drawn on this computer, or null where it can. */
    val problem: String?

    fun draw(picture: Picture): ImageBitmap?

    override fun close()
}
