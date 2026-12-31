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
import androidx.compose.ui.platform.LocalDensity
import com.isycat.compose.ditto.Ditto
import com.isycat.ditto3d.renderer.CanvasRenderer
import com.isycat.ditto3d.renderer.Renderer
import com.isycat.ditto3d.renderer.open
import kotlinx.browser.document
import org.w3c.dom.HTMLCanvasElement

/**
 * In a page the renderer draws only onto a canvas of its own. That one lies behind Compose's, which is cleared where the picture is, so
 * that all else still shows on top. For this the page's body must be transparent.
 */
@Composable
internal actual fun RenderedPicture(picture: Picture, modifier: Modifier) {
    val isOver = LocalIsOverPicture.current
    val canvas = remember { CanvasBehind(isOver) }
    DisposableEffect(canvas) { onDispose { canvas.close() } }
    LaunchedEffect(canvas) { canvas.open() }
    if (canvas.state == CanvasBehind.State.FAILED) return NothingDrawn("the browser has no WebGPU", modifier)
    val density = LocalDensity.current.density
    val ground = Ditto.colors.surface
    val isReady = canvas.state == CanvasBehind.State.READY
    DisposableEffect(isReady, picture) {
        canvas.draw(picture)
        onDispose {}
    }
    Box(
        modifier.onGloballyPositioned { canvas.place(it.boundsInWindow(), density) }.drawBehind {
            if (isReady) drawRect(Color.Transparent, blendMode = BlendMode.Clear) else drawRect(ground)
        },
    )
}

/** A canvas behind Compose's, and before the others there if it [isOver] them. */
private class CanvasBehind(isOver: Boolean) : AutoCloseable {
    private val canvas = document.createElement("canvas") as HTMLCanvasElement
    private var renderer: Renderer? = null
    private var output: CanvasRenderer? = null
    private var isClosed = false

    var state by mutableStateOf(State.OPENING)
        private set

    init {
        canvas.style.apply {
            position = "fixed"
            zIndex = if (isOver) "-1" else "-2"
            setProperty("pointer-events", "none")
        }
        document.body?.prepend(canvas)
    }

    suspend fun open() {
        // What is drawn are overlays, which its own smoothing leaves out.
        val opened = Renderer.open(smooth = false)
        if (isClosed) {
            opened?.close()
            return
        }
        renderer = opened
        output = opened?.let { CanvasRenderer(it, canvas) }
        state = if (opened == null) State.FAILED else State.READY
    }

    fun draw(picture: Picture) {
        output?.render(picture.frame, emptyList(), picture.overlays)
    }

    fun place(bounds: Rect, density: Float) = with(canvas.style) {
        left = "${bounds.left / density}px"
        top = "${bounds.top / density}px"
        width = "${bounds.width / density}px"
        height = "${bounds.height / density}px"
    }

    override fun close() {
        isClosed = true
        output?.close()
        renderer?.close()
        canvas.remove()
    }

    enum class State { OPENING, READY, FAILED }
}
