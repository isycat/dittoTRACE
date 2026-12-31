package dittotrace.app

import dittotrace.schematic.editing.SymbolAttribute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PartsDocumentTest {
    private val design = Sample.entries.first().open(null)
    private val table = design.partsTable
    private val capacitors get() = table.parts.filter { it.reference.startsWith("C") }

    @Test
    fun partsAreGroupedAndTheLargestGroupIsFirst() {
        val groups = table.groups(table.parts)
        assertEquals(table.parts.size, groups.sumOf { it.rows.size })
        assertEquals(groups.map { it.rows.size }.sortedDescending(), groups.map { it.rows.size })
        assertTrue(groups.any { it.name.startsWith("Capacitors, ") })
        assertEquals(table.parts.size, table.parts.distinctBy { it.reference }.size, "Each part has one row, whatever units it has")
    }

    @Test
    fun theFilterDoesNotCareForSpaces() {
        val value = capacitors.first().value
        table.filter = value.filterNot { it.isWhitespace() }
        assertTrue(table.groups(table.parts).flatMap { it.rows }.all { it.value == value })
        table.filter = value.uppercase()
        assertTrue(table.groups(table.parts).isNotEmpty())
        table.filter = "nothing is called this"
        assertTrue(table.groups(table.parts).isEmpty())
    }

    @Test
    fun severalAreChangedAsOneStep() {
        val before = design.project
        val count = capacitors.size
        assertTrue(count > 1)
        PartsEdits(design, capacitors).set(PartFact.MAKER, "Murata")
        assertEquals(count, capacitors.count { it[PartFact.MAKER] == "Murata" })
        design.undo.undo()
        assertEquals(before, design.project)
        PartsEdits(design, capacitors).set("LCSC", "C1525")
        assertTrue(capacitors.all { it["LCSC"] == "C1525" })
        PartsEdits(design, capacitors).mark("Fitted", SymbolAttribute.NOT_FITTED, isLeftOut = true)
        assertFalse(capacitors.any { it.isFitted })
        assertTrue(table.parts.any { it.isFitted })
    }

    @Test
    fun aColumnComesAndGoes() {
        assertTrue("LCSC" in table.fields)
        table.turn("LCSC")
        assertEquals(listOf("LCSC"), table.columns)
        table.turn("LCSC")
        assertTrue(table.columns.isEmpty())
    }

    @Test
    fun choosingPartsShowsTheirSheet() {
        design.choose(capacitors)
        assertEquals(DesignDocument.Side.SCHEMATIC, design.side)
        val path = checkNotNull(design.sheets.path)
        assertEquals(capacitors.filter { it.key.sheet == path }.size, design.sheets[path].chosen.size)
    }
}
