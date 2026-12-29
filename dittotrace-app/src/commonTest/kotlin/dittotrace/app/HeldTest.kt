package dittotrace.app

import com.isycat.compose.ditto.Ray
import com.isycat.compose.ditto.Vec3
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.painting.FlatEye
import dittotrace.painting.SolidMesh
import dittotrace.painting.SolidPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The lists of presses that are held still. */
class HeldTest {
    private val plain = Pressing(adds = false, next = false)

    @Test
    fun theBoardListsWhatAPressChoosesThenTheRestAndPartsLast() {
        val document = SmallDesign.document(SmallDesign.board(CROSSED)).also {
            it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project)
        }
        val choice = document.tools.choice
        val at = Point(10_000_000, 10_000_000)
        val rows = choice.under(document, at, 100_000)
        assertEquals(setOf("Track", "J1, pad 1"), rows.take(2).map { it.name }.toSet())
        assertEquals("J1" to "Plug", rows.drop(2).single().run { name to detail })
        rows.first { it.name == "J1, pad 1" }.choose(false)
        assertEquals("1", choice.chosenPad?.pad?.number)
        rows.last().choose(false)
        assertEquals(null, choice.chosenPad)
        rows.first { it.name == "Track" }.choose(true)
        assertEquals(2, choice.items.size)
        assertTrue(choice.under(document, Point(30_000_000, 15_000_000), 100_000).isEmpty())
    }

    @Test
    fun aSymbolListsWhatIsDrawnThereAndNotTheRoomInItsBox() {
        val design = DesignType.untitled()
        val part = PartDocument(design, NewInSymbol.part(LibraryId("x", "Chip")), design.home, null)
        val tools = part.tools
        part.sight(tools)
        val before = part.symbol.items.size
        tools.take(SymbolPen.LINE)
        listOf(40 to 40, 60 to 60, 60 to 60).forEach { (x, y) -> tools.press(Point(x * PITCH, y * PITCH), plain) }
        tools.putAway()
        assertEquals(before + 1, part.symbol.items.size)
        assertTrue(tools.under(Point(45 * PITCH, 55 * PITCH)).isEmpty())
        val row = tools.under(Point(50 * PITCH, 50 * PITCH)).single()
        row.choose(false)
        assertEquals(setOf(before), tools.chosen)
    }

    private fun PartDocument.sight(tools: SymbolTools) {
        tools.sight.eye = FlatEye(0.0, 0.0, 0.1, false, FlatEye.SHEET_UNITS)
    }

    @Test
    fun spaceListsAllAlongTheRayTheNearestFirst() {
        val parts = listOf(part(1, 0.0), part(2, 5.0), part(3, 5.0, x = 10.0))
        val ray = Ray(Vec3(0.2, 20.0, 0.2), Vec3(0.0, -1.0, 0.0))
        assertEquals(listOf(2, 1), parts.along(ray).map { it.handle })
        // In the box around the part, but beside its triangle.
        assertTrue(parts.along(Ray(Vec3(0.9, 20.0, 0.9), Vec3(0.0, -1.0, 0.0))).isEmpty())
    }

    /** A triangle at the height [y] with its square corner at [x]. */
    private fun part(handle: Int, y: Double, x: Double = 0.0): SolidPart {
        val corners = listOf(x to 0.0, x + 1 to 0.0, x to 1.0).flatMap { (at, z) ->
            listOf(at, y, z).map { it.toFloat().toRawBits() } + List(SolidMesh.NUMBERS - 3) { 0 }
        }
        val mesh = SolidMesh(corners.toIntArray(), intArrayOf(0, 1, 2))
        return SolidPart(handle, mesh, 1.0, true, SolidPart.Corner(x, y, 0.0), SolidPart.Corner(x + 1, y, 1.0))
    }

    @Test
    fun sameNamesGetNumbers() {
        assertEquals(listOf("Track (1)", "Pad 1", "Track (2)"), numbered(listOf("Track", "Pad 1", "Track")))
    }

    private companion object {
        const val ID = "11111111-1111-4111-8111-1111111110"
        const val CROSSED = """(kicad_pcb (version 20241229) (generator "pcbnew") (general (thickness 1.6)) (paper "A4")
        (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (25 "Edge.Cuts" user)) (setup (pad_to_mask_clearance 0)) (net 0 "") (net 1 "/A")
        (footprint "Plug" (layer "F.Cu") (uuid "${ID}01") (at 10 10)
            (property "Reference" "J1" (at 0 -7 0) (layer "F.SilkS") (uuid "${ID}02") (effects (font (size 1 1) (thickness 0.15))))
            (property "Value" "Plug" (at 0 7 0) (layer "F.Fab") (uuid "${ID}03") (effects (font (size 1 1) (thickness 0.15))))
            (pad "1" smd rect (at 0 0) (size 2 2) (layers "F.Cu") (net 1 "/A") (uuid "${ID}04")))
        (segment (start 10 10) (end 20 10) (width 0.2) (layer "F.Cu") (net 1) (uuid "${ID}05"))
        (gr_rect (start 0 0) (end 40 20) (stroke (width 0.1) (type default)) (fill none) (layer "Edge.Cuts") (uuid "${ID}08"))
        )"""
    }
}
