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
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

@OptIn(ExperimentalForeignApi::class)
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
        val draws = shelf?.draws(picture.solids).orEmpty()
        pixels.usePinned { reader.render(frame, draws, picture.overlays, PixelTarget(it.addressOf(0), size.toLong())) }
        val bitmap = Bitmap()
        bitmap.allocPixels(ImageInfo.makeN32(frame.width, frame.height, ColorAlphaType.OPAQUE))
        bitmap.installPixels(pixels)
        return bitmap.shrunk(picture.finer).asComposeImageBitmap()
    }

    actual fun free(drawn: ImageBitmap) = drawn.asSkiaBitmap().close()

    actual override fun close() {
        reader?.close()
        renderer?.close()
    }

    private companion object {
        const val PIXEL_BYTES = 4
    }
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun Renderer.send(id: Long, mesh: SolidMesh) = mesh.corners.usePinned { corners ->
    mesh.indices.usePinned { indices ->
        val points = MemoryView(corners.addressOf(0), mesh.corners.size.toLong() * Int.SIZE_BYTES)
        val order = MemoryView(indices.addressOf(0), mesh.indices.size.toLong() * Int.SIZE_BYTES)
        setMesh(id, MeshData(points, mesh.corners.size / SolidMesh.NUMBERS, order, mesh.indices.size))
    }
}
