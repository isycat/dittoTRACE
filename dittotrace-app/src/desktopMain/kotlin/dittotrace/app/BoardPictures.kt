package dittotrace.app

import androidx.compose.ui.graphics.ImageBitmap

/** Draws frames with ditto3D-renderer into pictures that Compose shows. It is used and closed on one thread. */
internal expect class BoardPictures() : AutoCloseable {
    /** Why nothing can be drawn on this computer, or null where it can. */
    val problem: String?

    fun draw(picture: Picture): ImageBitmap?

    /** Frees a picture from [draw] that is no longer shown. Garbage collection takes no account of its size, so it comes late. */
    fun free(drawn: ImageBitmap)

    override fun close()
}
