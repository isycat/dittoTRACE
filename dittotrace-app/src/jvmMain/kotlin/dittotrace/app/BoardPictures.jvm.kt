package dittotrace.app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.FrameReader
import com.isycat.ditto3d.renderer.Overlays
import com.isycat.ditto3d.renderer.PixelTarget
import com.isycat.ditto3d.renderer.Renderer
import com.isycat.ditto3d.renderer.open
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo
import java.lang.foreign.MemorySegment

internal actual class BoardPictures actual constructor() : AutoCloseable {
    private val messages = ArrayList<String>()
    private val renderer = Renderer.open { messages += it }
    private val reader = renderer?.let(::FrameReader)
    private var pixels = ByteArray(0)

    actual val problem: String? get() = if (renderer == null) messages.joinToString("\n") else null

    actual fun draw(frame: Frame, overlays: Overlays): ImageBitmap? {
        val reader = reader ?: return null
        val size = frame.width * frame.height * PIXEL_BYTES
        if (pixels.size != size) pixels = ByteArray(size)
        reader.render(frame, emptyList(), overlays, PixelTarget(MemorySegment.ofArray(pixels)))
        return bitmapOf(frame, pixels)
    }

    actual override fun close() {
        reader?.close()
        renderer?.close()
    }
}

private const val PIXEL_BYTES = 4

private fun bitmapOf(frame: Frame, pixels: ByteArray): ImageBitmap {
    val bitmap = Bitmap()
    bitmap.allocPixels(ImageInfo.makeN32(frame.width, frame.height, ColorAlphaType.OPAQUE))
    bitmap.installPixels(pixels)
    return bitmap.asComposeImageBitmap()
}
