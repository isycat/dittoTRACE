package dittotrace.app

import com.isycat.ditto3d.renderer.Background
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.OverlayVertices
import com.isycat.ditto3d.renderer.Overlays
import dittotrace.painting.SolidMesh
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Only native programs hand their arrays to the renderer by address, and an empty one has none. */
class BoardPicturesTest {
    private val nothing = SolidMesh(IntArray(0), IntArray(0))
    private val triangle = SolidMesh(IntArray(3 * SolidMesh.NUMBERS), intArrayOf(0, 1, 2))
    private val ground = floatArrayOf(0f, 0f, 0f, 1f)
    private val frame = frameOf(SolidEye.around(40.0, 20.0, 80, 60))

    private fun frameOf(eye: SolidEye) = Frame(eye.width, eye.height, eye.camera(), Background(ground, ground))

    /** The board of a file with this [content] in space, as a view shows it first. */
    private fun board(content: String): Picture {
        val document = SmallDesign.document(
            SmallDesign.board(
                """(kicad_pcb (version 20241229) (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (25 "Edge.Cuts" user)) $content)""",
            ),
        )
        val solid = OpenBoard.of(document.project, checkNotNull(document.board)).solid
        assertTrue(solid.board.isEmpty)
        return Picture(frameOf(SolidEye.around(solid.width, solid.depth, 80, 60)), solids = listOf(Solid(0, solid.board)))
    }

    /** Draws one picture after the other, where this computer can draw. */
    private fun draw(vararg pictures: Picture) = BoardPictures().use { drawing ->
        if (drawing.problem == null) for (picture in pictures) drawing.free(assertNotNull(drawing.draw(picture)))
    }

    @Test
    fun aNewBoardIsDrawn() = draw(board(""))

    @Test
    fun aBoardWhoseOutlineIsNotClosedIsDrawn() =
        draw(board("""(gr_line (start 0 0) (end 40 0) (stroke (width 0.1) (type default)) (layer "Edge.Cuts"))"""))

    @Test
    fun aBoardCanLoseItsShapeAndGetItBack() =
        draw(*listOf(triangle, nothing, triangle).map { Picture(frame, solids = listOf(Solid(0, it), Solid(1, triangle))) }.toTypedArray())

    @Test
    fun nothingOnAFlatBoardIsDrawn() = draw(Picture(frame, Overlays(OverlayVertices(FloatArray(0), version = 1))))
}
