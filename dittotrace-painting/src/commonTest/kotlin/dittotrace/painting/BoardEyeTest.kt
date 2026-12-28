package dittotrace.painting

import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Layer
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoardEyeTest {
    private val eye = BoardEye(50.0, 40.0, 0.1)

    @Test
    fun zoomingKeepsWhatIsUnderThePointer() {
        for (from in listOf(eye, eye.turnedOver())) {
            val before = from.pointAt(120.0, -80.0)
            assertNear(before, from.zoomed(3.0, 120.0, -80.0).pointAt(120.0, -80.0))
        }
    }

    @Test
    fun draggingTakesTheBoardAlong() {
        for (from in listOf(eye, eye.turnedOver())) assertNear(from.pointAt(10.0, 20.0), from.dragged(30.0, -5.0).pointAt(40.0, 15.0))
    }

    @Test
    fun fromTheBackLeftIsRight() {
        assertEquals(Point(51_000_000, 40_000_000), eye.pointAt(10.0, 0.0))
        assertEquals(Point(49_000_000, 40_000_000), eye.turnedOver().pointAt(10.0, 0.0))
    }

    @Test
    fun theWholeBoardFitsInTheView() {
        val all = BoardEye.around(Box(0, 0, 100_000_000, 50_000_000), width = 1000, height = 200)
        val corner = all.pointAt(-500.0, -100.0)
        assertTrue(corner.x < 0 && corner.y < 0)
    }

    @Test
    fun aPointOfTheBoardIsProjectedToItsPixel() {
        val matrix = eye.projection(800, 600, 45.0, 45.0)
        // Ten millimetres right of the middle of the view are 100 pixels, a quarter of the way to its edge.
        assertTrue(abs(matrix[0] * (60 - 45) + matrix[12] - 0.25f) < 1e-5f)
        assertTrue(abs(matrix[5] * (40 - 45) + matrix[13]) < 1e-5f)
    }

    @Test
    fun copperLayersGoFromFrontToBack() {
        assertEquals(listOf(Layer.FRONT_COPPER, Layer.BACK_COPPER), copperLayers(2))
        assertEquals(listOf(0, 1, 2, 31), copperLayers(4).map { it.copperOrdinal })
    }

    private fun assertNear(expected: Point, actual: Point) =
        assertTrue(abs(expected.x - actual.x) <= 2 && abs(expected.y - actual.y) <= 2, "$expected and $actual")
}
