package dittotrace.painting

import dittotrace.expressions.Surroundings
import dittotrace.model.UuidPath
import dittotrace.schematic.files.loadSchematic
import dittotrace.schematic.view.SheetView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SheetPaintingTest {
    private val painting = SheetPainting(viewOf(SHEET))

    @Test
    fun aWireIsWhereItWasDrawn() {
        val corners = painting.triangles().corners().toList().chunked(NUMBERS)
        assertEquals(10f, corners.maxOf { it[0] } - corners.minOf { it[0] }, 0.2f)
        assertEquals(20.0, painting.fromX, 0.01)
        assertEquals(30.0, painting.fromY, 0.01)
    }

    @Test
    fun whatIsChosenIsLit() {
        val wire = painting.triangles().corners()
        val lit = painting.triangles(setOf(0)).corners()
        assertEquals(wire.size, lit.size)
        assertTrue(lit.colours().single() != wire.colours().single())
        assertEquals(wire.colours(), painting.triangles(setOf(7)).corners().colours())
    }

    private fun FloatArray.colours() = toList().chunked(NUMBERS).map { it.drop(3) }.toSet()

    private companion object {
        const val NUMBERS = 7
        const val SHEET = """(kicad_sch (version 20250114) (generator "eeschema") (uuid "11111111-1111-4111-8111-111111111111")
            (paper "A4") (lib_symbols)
            (wire (pts (xy 15 30) (xy 25 30)) (stroke (width 0) (type default)) (uuid "22222222-2222-4222-8222-222222222222"))
            (sheet_instances (path "/" (page "1"))))"""

        fun viewOf(sheet: String): SheetView {
            val schematic = checkNotNull(loadSchematic("a.kicad_sch") { sheet.encodeToByteArray() }).schematic
            val path: UuidPath = schematic.hierarchy.places.single().path
            return SheetView(path, NoSurroundings).also { check(it.update(schematic)) }
        }
    }
}

internal object NoSurroundings : Surroundings {
    override fun now(): Long = 0

    override fun clockOffset(time: Long): Int = 0

    override fun random(): Double = 0.0
}
