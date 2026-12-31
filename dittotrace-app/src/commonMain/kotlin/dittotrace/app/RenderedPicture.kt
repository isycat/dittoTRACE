package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.EmptyState
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.MeshDraw
import com.isycat.ditto3d.renderer.Overlays
import com.isycat.ditto3d.renderer.Renderer
import dittotrace.painting.SolidMesh

/** What ditto3D-renderer is to draw. The [frame] has so many times [finer] pixels each way than it is shown with. */
internal class Picture(val frame: Frame, val overlays: Overlays = Overlays(), val solids: List<Solid> = emptyList(), val finer: Int = 1)

/** A [mesh] in a picture, by an [id] that no other one there has. One that is [chosen] gets a line around it. */
internal class Solid(val id: Long, val mesh: SolidMesh, val chosen: Boolean = false)

/**
 * Sends the meshes of pictures to a [renderer], each once for as long as it stays the same. One without triangles, as a board has until
 * its outline is closed, is neither sent nor drawn: an empty array has no address to read from.
 */
internal class SolidShelf(private val renderer: Renderer) {
    private val sent = HashMap<Long, SolidMesh>()

    fun draws(solids: List<Solid>): List<MeshDraw> {
        val seen = solids.filter { !it.mesh.isEmpty }
        val wanted = seen.mapTo(HashSet()) { it.id }
        for (id in sent.keys.filter { it !in wanted }) {
            renderer.removeMesh(id)
            sent -= id
        }
        for (solid in seen) {
            if (sent[solid.id] === solid.mesh) continue
            renderer.send(solid.id, solid.mesh)
            sent[solid.id] = solid.mesh
        }
        return seen.map { MeshDraw(it.id, selected = it.chosen) }
    }
}

/** Gives [mesh] to this renderer under [id], in the memory that it reads from here. */
internal expect fun Renderer.send(id: Long, mesh: SolidMesh)

/** Whether a picture lies over another one, which the page has to know: it draws both behind all else. */
internal val LocalIsOverPicture = staticCompositionLocalOf { false }

/** Shows [picture] in all of [modifier]'s place, at whatever size it is drawn, or says why this computer can't. */
@Composable
internal expect fun RenderedPicture(picture: Picture, modifier: Modifier)

@Composable
internal fun NothingDrawn(problem: String, modifier: Modifier) =
    Box(modifier, Alignment.Center) { ViewEmpty("This can’t be drawn on this computer: $problem", Modifier) }
