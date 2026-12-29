package dittotrace.app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.FrameReader
import com.isycat.ditto3d.renderer.MemoryView
import com.isycat.ditto3d.renderer.MeshData
import com.isycat.ditto3d.renderer.PixelTarget
import com.isycat.ditto3d.renderer.Renderer
import com.isycat.ditto3d.renderer.open
import dittotrace.painting.SolidMesh
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.JAVA_INT

internal actual class BoardPictures actual constructor() : AutoCloseable {
    private val messages = ArrayList<String>()
    private val renderer = Renderer.open { messages += it }
    private val reader = renderer?.let(::FrameReader)
    private val shelf = renderer?.let(::SolidShelf)
    private var pixels = ByteArray(0)

    actual val problem: String? get() = if (renderer == null) messages.joinToString("\n") else null

    actual fun draw(picture: Picture): ImageBitmap? {
        val frame = picture.frame
        val reader = reader ?: return null
        val size = frame.width * frame.height * PIXEL_BYTES
        if (pixels.size != size) pixels = ByteArray(size)
        reader.render(frame, shelf?.draws(picture.solids).orEmpty(), picture.overlays, PixelTarget(MemorySegment.ofArray(pixels)))
        return bitmapOf(frame, pixels).shrunk(picture.finer).asComposeImageBitmap()
    }

    actual fun free(drawn: ImageBitmap) = drawn.asSkiaBitmap().close()

    actual override fun close() {
        reader?.close()
        renderer?.close()
    }
}

private const val PIXEL_BYTES = 4

private fun bitmapOf(frame: Frame, pixels: ByteArray): Bitmap {
    val bitmap = Bitmap()
    bitmap.allocPixels(ImageInfo.makeN32(frame.width, frame.height, ColorAlphaType.OPAQUE))
    bitmap.installPixels(pixels)
    return bitmap
}

internal actual fun Renderer.send(id: Long, mesh: SolidMesh) = Arena.ofConfined().use { arena ->
    fun view(numbers: IntArray) = arena.allocate(JAVA_INT, numbers.size.toLong()).let {
        MemorySegment.copy(numbers, 0, it, JAVA_INT, 0, numbers.size)
        MemoryView(it)
    }
    setMesh(id, MeshData(view(mesh.corners), mesh.corners.size / SolidMesh.NUMBERS, view(mesh.indices), mesh.indices.size))
}
