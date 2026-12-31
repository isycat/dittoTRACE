package dittotrace.app

import dittotrace.schematic.editing.SymbolAttribute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class SeveralOnSheetTest {
    @Test
    fun partsAreChangedTogetherInOneStep() {
        val document = Sample.entries.first().open(null)
        val before = document.project
        val open = OpenSchematic.of(before)!!
        document.sheets.nets = open
        document.sheets.read = open.sheet(open.placeShown(document.sheets)!!.path)
        document.sheetTools.copying.chooseAll()
        val parts = document.sheetTools.choice.partsOf(open)
        assertEquals(open.parts.values.flatten().map { it.reference }.toSet(), parts.map { it.reference }.toSet())
        document.changeParts(parts.map { it.key }, "Change", mapOf("Value" to "7"), mapOf(SymbolAttribute.NOT_FITTED to true))
        val now = OpenSchematic.of(document.project)!!
        val changed = parts.map { now.part(it.key)!! }
        assertEquals(setOf("7" to false), changed.map { it.value to it.isFitted }.toSet())
        document.undo.undo()
        assertSame(before, document.project)
    }
}
