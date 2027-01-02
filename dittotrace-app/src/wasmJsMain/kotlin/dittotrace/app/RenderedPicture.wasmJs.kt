package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.isycat.compose.ditto.Ditto
import com.isycat.ditto3d.renderer.CanvasRenderer
import com.isycat.ditto3d.renderer.MemoryView
import com.isycat.ditto3d.renderer.MeshData
import com.isycat.ditto3d.renderer.Renderer
import com.isycat.ditto3d.renderer.open
import dittotrace.painting.SolidMesh
import kotlinx.browser.document
import kotlinx.browser.window
import org.khronos.webgl.Int32Array
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.set
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import toolkit.ui.PagePictures

/**
 * In a page the renderer draws only onto a canvas of its own. That one lies behind Compose's, which is cleared where the picture is, so
 * that all else still shows on top. For this the page's body must be transparent.
 */
@Composable
internal actual fun RenderedPicture(picture: Picture, modifier: Modifier) {
    val isOver = LocalIsOverPicture.current
    val isSolid = picture.solids.isNotEmpty()
    val canvas = remember { CanvasBehind(isOver, isSolid) }
    DisposableEffect(canvas) { onDispose { canvas.close() } }
    LaunchedEffect(canvas) { canvas.open() }
    if (canvas.state == CanvasBehind.State.FAILED) return NothingDrawn("the browser has no WebGPU", modifier)
    val ground = Ditto.colors.surface
    val isReady = canvas.state == CanvasBehind.State.READY
    DisposableEffect(isReady, picture) {
        canvas.draw(picture)
        onDispose {}
    }
    Box(
        modifier.onGloballyPositioned { canvas.place(it.boundsInWindow()) }.drawBehind {
            if (isReady) drawRect(Color.Transparent, blendMode = BlendMode.Clear) else drawRect(ground)
        },
    )
}

/** A canvas behind Compose's, and before the others there if it [isOver] them. */
private class CanvasBehind(isOver: Boolean, private val isSolid: Boolean) : AutoCloseable {
    private val place = document.createElement("div") as HTMLElement
    private val canvas = canvas()

    /** Shows what is on the [canvas] at half its size, where a browser would leave out pixels, and thin lines, as it shrinks it. */
    private val half = canvas()
    private var renderer: Renderer? = null
    private var shelf: SolidShelf? = null
    private var output: CanvasRenderer? = null
    private var isClosed = false

    /** What is on the [canvas], which a browser empties once it is shown: a picture of the page, as feedback has, draws it again. */
    private var shown: Picture? = null
    private val noLongerPictured = PagePictures.canvas({ canvas.takeIf { shown != null && it.style.display != "none" } }) { drawn ->
        shown?.let(::draw)
        drawn()
    }

    var state by mutableStateOf(State.OPENING)
        private set

    init {
        place.style.apply {
            position = "fixed"
            zIndex = if (isOver) "-1" else "-2"
            setProperty("pointer-events", "none")
        }
        place.append(canvas, half)
        document.body?.prepend(place)
    }

    suspend fun open() {
        // Its own smoothing leaves out overlays, which are all that is drawn of a flat board.
        val opened = Renderer.open(smooth = isSolid)
        if (isClosed) {
            opened?.close()
            return
        }
        renderer = opened
        shelf = opened?.let(::SolidShelf)
        output = opened?.let { CanvasRenderer(it, canvas) }
        state = if (opened == null) State.FAILED else State.READY
    }

    fun draw(picture: Picture) {
        shown = picture
        output?.render(picture.frame, shelf?.draws(picture.solids).orEmpty(), picture.overlays)
        val isHalved = output != null && picture.finer > 2
        if (isHalved) halve()
        canvas.style.display = if (isHalved) "none" else "block"
        half.style.display = if (isHalved) "block" else "none"
    }

    /** Each pixel becomes the middle of four, which a browser does without loss. The [canvas] is read before it is cleared for the next picture. */
    private fun halve() {
        half.width = canvas.width / 2
        half.height = canvas.height / 2
        val drawing = half.getContext("2d") as CanvasRenderingContext2D
        drawing.drawImage(canvas, 0.0, 0.0, half.width.toDouble(), half.height.toDouble())
    }

    private fun canvas() = (document.createElement("canvas") as HTMLCanvasElement).apply {
        style.position = "absolute"
        style.width = "100%"
        style.height = "100%"
    }

    /** Puts it where [bounds] are, in pixels of the screen. Those of the page are larger by its own ratio, whatever size the interface has. */
    fun place(bounds: Rect) = with(place.style) {
        val ratio = window.devicePixelRatio
        left = "${bounds.left / ratio}px"
        top = "${bounds.top / ratio}px"
        width = "${bounds.width / ratio}px"
        height = "${bounds.height / ratio}px"
    }

    override fun close() {
        isClosed = true
        noLongerPictured()
        output?.close()
        renderer?.close()
        place.remove()
    }

    enum class State { OPENING, READY, FAILED }
}

internal actual fun Renderer.send(id: Long, mesh: SolidMesh) =
    setMesh(id, MeshData(viewOf(mesh.corners), mesh.corners.size / SolidMesh.NUMBERS, viewOf(mesh.indices), mesh.indices.size))

private fun viewOf(numbers: IntArray): MemoryView {
    val array = Int32Array(numbers.size)
    for (i in numbers.indices) array[i] = numbers[i]
    return MemoryView(Uint8Array(array.buffer))
}
