package dittotrace.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.isycat.compose.ditto.Vec3
import dittotrace.painting.SolidMesh
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SolidViewTest {
    private val eye = SolidEye.around(40.0, 20.0, 800, 600)

    @Test
    fun theBoardIsAsLargeAsItsOutline() {
        val document = SmallDesign.document()
        val solid = OpenBoard.of(document.project, checkNotNull(document.board)).solid
        assertEquals(40.0, solid.width, 0.01)
        assertEquals(20.0, solid.depth, 0.01)
        assertEquals(1.6, solid.thickness, 0.001)
        val heights = (1 until solid.board.corners.size step SolidMesh.NUMBERS).map { Float.fromBits(solid.board.corners[it]) }
        assertTrue(heights.min() in -0.05f..0f && heights.max() in 1.6f..1.65f)
        assertTrue(solid.board.indices.all { it in 0 until solid.board.corners.size / SolidMesh.NUMBERS })
    }

    @Test
    fun aBoardIsSeenAsAWholeOnceItHasAShape() {
        fun solid(content: String) = SmallDesign.document(
            SmallDesign.board(
                """(kicad_pcb (version 20241229) (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (25 "Edge.Cuts" user)) $content)""",
            ),
        ).let { OpenBoard.of(it.project, checkNotNull(it.board)).solid }

        val closed = solid("""(gr_rect (start 0 0) (end 40 20) (stroke (width 0.1) (type default)) (layer "Edge.Cuts"))""")
        val sight = SolidSight()
        sight.fit(solid(""), IntSize(800, 600))
        sight.fit(closed, IntSize(800, 600))
        assertEquals(eye.distance, assertNotNull(sight.eye).distance, 0.1)
        sight.eye = eye.copy(distance = 7.0)
        sight.fit(closed, IntSize(400, 300))
        assertEquals(eye.copy(distance = 7.0, width = 400, height = 300), sight.eye)
    }

    @Test
    fun whatIsAtAPixelLiesOnItsRay() {
        val point = Vec3(7.0, 1.6, -4.0)
        val ray = eye.ray(assertNotNull(eye.at(point)))
        val way = point - ray.from
        assertTrue((way - ray.way * (way dot ray.way)).length < 0.01)
    }

    @Test
    fun theCameraPutsAPointWhereTheEyeSeesIt() {
        val point = Vec3(-9.0, 0.5, 6.0)
        val matrix = eye.camera().viewProjection
        fun row(i: Int) = matrix[i] * point.x + matrix[4 + i] * point.y + matrix[8 + i] * point.z + matrix[12 + i]
        val seen = assertNotNull(eye.at(point))
        assertEquals(seen.x, ((row(0) / row(3) + 1) * 400).toFloat(), 0.1f)
        assertEquals(seen.y, ((1 - row(1) / row(3)) * 300).toFloat(), 0.1f)
        assertTrue(abs(row(2) / row(3)) < 1)
    }

    @Test
    fun whatIsUnderThePointerStaysThereWhenAllComesCloser() {
        val pixel = Offset(200f, 420f)
        val before = eye.ray(pixel)
        val after = eye.zoomed(1.5, pixel).ray(pixel)
        assertTrue((before.way - after.way).length < 1e-6)
    }

    @Test
    fun withoutPerspectiveAPointIsStillOnItsRayAndWhereTheCameraPutsIt() {
        val flat = eye.copy(isOrthographic = true)
        val point = Vec3(-9.0, 0.5, 6.0)
        val seen = assertNotNull(flat.at(point))
        val ray = flat.ray(seen)
        val way = point - ray.from
        assertTrue((way - ray.way * (way dot ray.way)).length < 0.01)
        val matrix = flat.camera().viewProjection
        fun row(i: Int) = matrix[i] * point.x + matrix[4 + i] * point.y + matrix[8 + i] * point.z + matrix[12 + i]
        assertEquals(1.0, row(3), 1e-6)
        assertEquals(seen.x, ((row(0) + 1) * 400).toFloat(), 0.1f)
        assertEquals(seen.y, ((1 - row(1)) * 300).toFloat(), 0.1f)
        assertTrue(abs(row(2)) < 1)
        assertTrue(flat.camera().orthographic)
        val pixel = Offset(200f, 420f)
        val (before, after) = flat.ray(pixel) to flat.zoomed(1.5, pixel).ray(pixel)
        assertTrue((before.from - after.from).length < 1e-6)
    }

    @Test
    fun aDragAsFarAsTheViewIsHighIsHalfATurn() {
        val turned = eye.turned(Offset(600f, 0f))
        assertTrue((turned.turn.right + eye.turn.right).length < 1e-6)
    }

    @Test
    fun allOfWhatIsFramedIsInTheView() {
        val (low, high) = Vec3(5.0, 0.0, -9.0) to Vec3(11.0, 3.0, -2.0)
        for (from in listOf(eye, eye.lookingFrom(Vec3.X), eye.lookingFrom(Vec3.Y))) {
            val framed = from.framing(low, high)
            assertTrue((framed.turn.facing - from.turn.facing).length < 1e-9)
            val corners = listOf(low.x, high.x).flatMap { x ->
                listOf(low.y, high.y).flatMap { y -> listOf(low.z, high.z).map { z -> Vec3(x, y, z) } }
            }
            assertTrue(corners.map { assertNotNull(framed.at(it)) }.all { it.x in 0f..800f && it.y in 0f..600f })
        }
    }

    @Test
    fun theBoardIsNeverTurnedUpsideDown() {
        val turned = eye.turned(Offset(0f, 2_000f)).turned(Offset(0f, 2_000f))
        assertTrue(turned.turn.up.y >= 0)
    }

    @Test
    fun partsAreListedByTheirKinds() {
        assertEquals("Chips", kindOf("U4"))
        assertEquals("Connectors", kindOf("J10"))
        assertEquals("Others", kindOf("BT1"))
    }
}
