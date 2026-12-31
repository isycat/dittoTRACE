package dittotrace.app

import dittotrace.model.LibraryId
import dittotrace.project.Project
import dittotrace.project.withSchematic
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.editing.SymbolAttribute
import dittotrace.schematic.files.loadSchematic
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChosenPartTest {
    private val document = DesignDocument(FilePath.of("/small.dittotrace"), Project.empty("Small").withSchematic(sheet()), untitled = false)
    private val opened get() = OpenSchematic.of(document.project)!!
    private val key = opened.parts.values.flatten().single().key
    private val part get() = opened.part(key)!!

    @Test
    fun aPartIsReadWithItsPins() {
        assertEquals("R1", part.reference)
        assertEquals("10k", part.value)
        assertEquals("Device:R", "${part.symbol}")
        assertEquals(
            listOf(PartPin("1", "", "/IN"), PartPin("2", "", "")),
            part.pins.map {
                if (it.number ==
                    "2"
                ) {
                    it.copy(net = "")
                } else {
                    it
                }
            },
        )
        assertEquals(1, part.onBoard.single().steps.size)
        assertTrue(part.isFitted && part.isInPartsList)
    }

    @Test
    fun aChangeIsOneStepOfUndo() {
        document.changePart(key, "Change value", texts = mapOf("Value" to "22k"))
        assertEquals("22k", part.value)
        document.changePart(key, "Change maker", texts = mapOf(part.makerField to "Yageo"))
        assertEquals("Yageo", part.maker)
        document.undo.undo()
        document.undo.undo()
        assertEquals("10k", part.value)
        assertEquals("", part.maker)
    }

    @Test
    fun aPartCanBeLeftOut() {
        document.changePart(key, "Fitted", attributes = mapOf(SymbolAttribute.NOT_FITTED to true))
        assertFalse(part.isFitted)
        assertTrue(part.isInPartsList)
    }

    @Test
    fun whatChangesNothingIsNoStep() {
        document.changePart(key, "Change value", texts = mapOf("Value" to "10k"))
        assertFalse(document.dirty)
    }

    @Test
    fun aPartIsDrawnAsAnotherAndKeepsItsTexts() {
        assertNull(document.newerSymbol(part))
        val drawn = checkNotNull(part.drawn)
        document.drawPart(part, drawn.copy(id = LibraryId("Mine", "Coil")), "Change symbol")
        assertEquals("Mine:Coil", "${part.symbol}")
        assertEquals("10k", part.value)
        assertEquals("R1", part.reference)
        assertEquals("/IN", part.pins.first().net)
        document.undo.undo()
        assertEquals("Device:R", "${part.symbol}")
    }

    @Test
    fun itSaysWhatIsOtherInTheLibrary() {
        val drawn = checkNotNull(part.drawn)
        assertNull(NewerPart.changeOf(drawn, drawn))
        val less = drawn.copy(items = drawn.items.filter { (it as? LibraryPin)?.number != "2" })
        assertTrue(checkNotNull(NewerPart.changeOf(drawn, less)).startsWith("Symbol changed"))
    }

    private companion object {
        const val ID = "22222222-2222-4222-8222-22222222222"

        fun sheet() = checkNotNull(
            loadSchematic("a.kicad_sch") { path ->
                SHEET.encodeToByteArray().takeIf { path == "a.kicad_sch" }
            },
        ).schematic

        const val SHEET = """(kicad_sch (version 20250114) (generator "eeschema") (uuid "${ID}0") (paper "A4")
            (lib_symbols (symbol "Device:R" (pin_numbers (hide yes)) (in_bom yes) (on_board yes)
                (property "Reference" "R" (at 0 0 0)) (property "Value" "R" (at 0 0 0))
                (symbol "R_1_1"
                    (pin passive line (at 0 3.81 270) (length 1.27) (name "~") (number "1"))
                    (pin passive line (at 0 -3.81 90) (length 1.27) (name "~") (number "2")))))
            (label "IN" (at 50.8 46.99 0) (uuid "${ID}1"))
            (symbol (lib_id "Device:R") (at 50.8 50.8 0) (unit 1) (in_bom yes) (on_board yes) (dnp no) (uuid "${ID}2")
                (property "Reference" "R1" (at 53 50 0)) (property "Value" "10k" (at 53 52 0))
                (property "Footprint" "" (at 0 0 0))
                (pin "1" (uuid "${ID}3")) (pin "2" (uuid "${ID}4"))
                (instances (project "a" (path "/${ID}0" (reference "R1") (unit 1)))))
            (sheet_instances (path "/" (page "1"))))"""
    }
}
