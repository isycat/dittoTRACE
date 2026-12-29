package dittotrace.app

import com.isycat.compose.ditto.MenuItem
import com.isycat.editormodule.extension.SaveOutcome
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.project.withSchematic
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.PinDirection
import dittotrace.schematic.Symbol
import dittotrace.schematic.SymbolOrientation
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PartDocumentTest {
    private val design = DesignType.untitled()
    private val plain = Pressing(adds = false, next = false)

    private fun new() = PartDocument(design, NewInSymbol.part(LibraryId("x", "Chip")), design.home, null)

    @Test
    fun pinsPointAtTheBodyAndCountUp() {
        val part = new()
        part.tools.take(SymbolPen.PIN)
        part.tools.press(Point(-10 * PITCH, 100), plain)
        part.tools.press(Point(10 * PITCH, 0), plain)
        assertEquals(listOf("1", "2"), part.symbol.pins.map { it.number })
        assertEquals(listOf(PinDirection.RIGHT, PinDirection.LEFT), part.symbol.pins.map { it.direction })
        assertEquals(Point(-10 * PITCH, 0), part.symbol.pins.first().at)
        val index = part.symbol.items.indexOf(part.symbol.pins.first())
        assertEquals("7" to "CLK in", part.symbol.withPin(index, "7 CLK in").pins.first().run { number to name })
    }

    @Test
    fun whatIsChosenMovesTurnsAndGoes() {
        val part = new()
        val tools = part.tools
        tools.take(SymbolPen.PIN)
        tools.press(Point(-10 * PITCH, 0), plain)
        tools.take(SymbolPen.LINE)
        tools.keyActions.first { it.id.endsWith("drop") }.run()
        tools.chosen = setOf(1)
        assertTrue(tools.lift(Point(-10 * PITCH, 0)))
        tools.carry(Point(-10 * PITCH, 2 * PITCH + 50))
        tools.letGo(plain)
        assertEquals(Point(-10 * PITCH, 2 * PITCH), part.symbol.pins.single().at)
        tools.turn(SymbolOrientation.MIRROR_Y, "Mirror")
        assertEquals(PinDirection.LEFT, part.symbol.pins.single().direction)
        tools.delete()
        assertTrue(part.symbol.pins.isEmpty())
        part.undo.undo()
        assertEquals(1, part.symbol.pins.size)
    }

    @Test
    fun aFrameChoosesAndCopiesGetFreeNumbers() {
        val part = new()
        val tools = part.tools
        tools.take(SymbolPen.PIN)
        listOf(-2, 0, 2).forEach { tools.press(Point(-20 * PITCH, it * PITCH), plain) }
        tools.take(SymbolPen.LINE)
        tools.putAway()
        assertTrue(tools.lift(Point(-30 * PITCH, -10 * PITCH)))
        tools.carry(Point(-10 * PITCH, 10 * PITCH))
        tools.letGo(plain)
        assertEquals(3, tools.chosen.size)
        tools.copying.copy()
        tools.copying.pointer = Point(20 * PITCH, 0)
        tools.copying.paste()
        assertEquals(listOf("1", "2", "3", "4", "5", "6"), part.symbol.pins.map { it.number })
        assertEquals(3, tools.chosen.size)
    }

    @Test
    fun textsMoveAndAreHiddenAndShownAgain() {
        val part = new()
        val tools = part.tools
        val letter = part.symbol.field(FieldKind.REFERENCE)!!
        tools.chosen = setOf(-1)
        assertTrue(tools.lift(letter.at))
        tools.carry(letter.at + Point(3 * PITCH, 0))
        tools.letGo(plain)
        assertEquals(letter.at + Point(3 * PITCH, 0), part.symbol.field(FieldKind.REFERENCE)!!.at)
        tools.delete()
        assertEquals(false, part.symbol.field(FieldKind.REFERENCE)!!.isVisible)
        val again = tools.menus.overView().first().entries().filterIsInstance<MenuItem>().single { it.text == "Show the letter" }
        again.onClick!!()
        assertEquals(true, part.symbol.field(FieldKind.REFERENCE)!!.isVisible)
    }

    @Test
    fun everyItemIsDrawnAndCanBeLit() {
        val part = new()
        val drawing = assertNotNull(SymbolDrawing.of(part.symbol, 1))
        val plain = drawing.triangles(emptySet()).corners()
        assertTrue(plain.isNotEmpty())
        assertTrue(!plain.contentEquals(drawing.triangles(setOf(0)).corners()))
    }

    @Test
    fun aNewPartIsSavedInTheDesign() = runTest {
        val part = new()
        assertTrue(part.dirty)
        assertEquals(SaveOutcome.Saved, part.saveAndWait())
        assertTrue(!part.dirty)
        assertTrue(PartLibraries.ofFiles(design.project).symbols.keys.any { it.name == "Chip" })
        part.change("Rename", part.symbol.copy(id = part.symbol.id.copy(name = "Other")))
        assertEquals(SaveOutcome.Saved, part.saveAndWait())
        assertEquals(listOf("Other"), PartLibraries.ofFiles(design.project).symbols.keys.map { it.name })
        assertIs<SaveOutcome.NotSaved>(new().apply { change("Rename", symbol.copy(id = LibraryId("x", "Other"))) }.saveAndWait())
    }

    @Test
    fun partsFollowTheFootprintThatCameWithTheApp() = runTest {
        val empty = design.project.loadSchematic()!!
        val resistor = DittoParts.libraries.symbols.values.first { it.name == "Resistor" }
        val usual = assertNotNull(DittoParts.libraries.footprints.keys.firstOrNull())
        val path = empty.files.keys.first()
        val sheet = NewOnSheet(
            empty,
            path,
        ).symbol(resistor.with(FieldKind.FOOTPRINT, "$usual"), Point.ZERO, footprint = "$usual").schematic!!
        design.change("Add", design.project.withSchematic(sheet))
        PartDocument.openFootprint(design, usual, null)
        val part = design.parts.single()
        part.change("Change", part.footprint.copy(pads = part.footprint.pads.drop(1)))
        assertEquals(SaveOutcome.Saved, part.saveAndWait())
        val placed = design.project.loadSchematic()!!.files.values.first().items.items.filterIsInstance<Symbol>().single()
        val name = assertNotNull(LibraryId.parse(placed.fields.first { it.kind == FieldKind.FOOTPRINT }.text))
        assertEquals(usual.name, name.name)
        assertTrue(name.library != DittoParts.NAME)
    }

    @Test
    fun partsOnTheSheetFollowWhatIsSaved() = runTest {
        val empty = design.project.loadSchematic()!!
        val resistor = DittoParts.libraries.symbols.values.first { it.name == "Resistor" }
        design.change(
            "Add",
            design.project.withSchematic(
                NewOnSheet(empty, empty.files.keys.first()).symbol(resistor.with(FieldKind.VALUE, "10k"), Point.ZERO).schematic!!,
            ),
        )
        val file = design.project.loadSchematic()!!.files.values.first()
        val placed = file.items.items.filterIsInstance<Symbol>().first { file.librarySymbol(it)?.isPower == false }
        val old = file.librarySymbol(placed)!!.copy(id = placed.source).with(FieldKind.VALUE, "Resistor")
        val part = PartDocument(design, old, design.home, old.id)
        part.change("Name", old.copy(items = old.items.map { if (it is LibraryPin) it.copy(name = "NEW") else it }))
        assertEquals(SaveOutcome.Saved, part.saveAndWait())
        val after = design.project.loadSchematic()!!.files.values.first()
        val symbol = after.items.items.filterIsInstance<Symbol>().first { it.id == placed.id }
        assertTrue(after.librarySymbol(symbol)!!.pins.all { it.name == "NEW" })
        assertEquals(part.keptAs, symbol.source)
        assertEquals(placed.fields, symbol.fields.filter { it.text.isNotEmpty() || it.kind == FieldKind.DATASHEET })
    }
}
