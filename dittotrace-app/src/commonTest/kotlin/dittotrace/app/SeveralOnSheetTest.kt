package dittotrace.app

import com.isycat.compose.ditto.MenuItem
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

    @Test
    fun aPartInTheListIsOpenedFromAnySheet() {
        val document = Sample.entries.first().open(null)
        val open = OpenSchematic.of(document.project)!!
        val part = open.parts.values.flatten().first().key
        fun offered() = document.sheetTools.menus.onPart(open, part).filterIsInstance<MenuItem>().map { it.text }
        assertEquals(listOf(EDIT_PART), offered(), "Before its sheet is in the view")
        document.sheets.read = open.sheet(part.sheet)
        document.sheets[part.sheet].choose(setOf(part.item), open.parts[part.sheet].orEmpty())
        assertEquals(EDIT_PART, offered().first())
        assertEquals("Delete", offered().last())
    }
}
