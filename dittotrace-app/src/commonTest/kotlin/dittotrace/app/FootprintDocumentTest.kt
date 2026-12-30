package dittotrace.app

import com.isycat.editormodule.extension.SaveOutcome
import dittotrace.board.BoardShape
import dittotrace.board.Footprint
import dittotrace.board.Pad
import dittotrace.board.PadShape
import dittotrace.drawing.Figure
import dittotrace.files.LibraryTable
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.painting.FlatEye
import dittotrace.project.withLibraries
import dittotrace.schematic.FieldKind
import kotlinx.coroutines.test.runTest
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.systemFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FootprintDocumentTest {
    private val design = DesignType.untitled()
    private val plain = Pressing(adds = false, next = false)

    private fun new(design: DesignDocument = this.design, home: PartHome = design.home) =
        PartDocument(design, NewInSymbol.part(LibraryId("x", "Chip")), home, null).also { it.side = PartDocument.Side.FOOTPRINT }

    private fun PartDocument.pressed(pen: FootprintPen, at: List<Point>) {
        footprintTools.take(pen)
        for (each in at) footprintTools.press(each, plain)
    }

    @Test
    fun padsCountUpAndAreLikeTheLastOne() {
        val part = new()
        part.pressed(FootprintPen.PAD, listOf(Point(-1_004_000, 0)))
        part.footprintTools.edit("Shape") { (it as Pad).withKind(PadShape.Kind.OVAL) }
        part.pressed(FootprintPen.PAD, listOf(Point(1_000_000, 0)))
        part.pressed(FootprintPen.HOLE, listOf(Point(0, 2_000_000)))
        val pads = part.footprint.pads
        assertEquals(listOf("1", "2", ""), pads.map { it.number })
        assertEquals(PadShape.Kind.OVAL, pads[1].stack.main.kind)
        assertEquals(Point(-1_000_000, 0), pads[0].at)
        assertEquals(Pad.Kind.HOLE, pads[2].kind)
        part.undo.undo()
        assertEquals(2, part.footprint.pads.size)
    }

    @Test
    fun whatIsChosenMovesTurnsAndGoes() {
        val part = new()
        val tools = part.footprintTools
        part.pressed(FootprintPen.PAD, listOf(Point.ZERO))
        part.pressed(
            FootprintPen.LINE,
            listOf(Point(3_000_000, 0), Point(4_000_000, 0), Point(4_000_000, 1_000_000), Point(4_000_000, 1_000_000)),
        )
        assertEquals(2, part.footprint.drawings.size)
        // Once for the lines that go on, once for the tool, and once for the sketch.
        repeat(3) { tools.keyActions.first { it.id.endsWith("drop") }.run() }
        tools.sight.eye = FlatEye(0.0, 0.0, FlatEye.TRUE_SIZE / 1000, units = FlatEye.BOARD_UNITS)
        tools.press(Point(100_000, 100_000), plain)
        assertEquals(part.footprint.pads.map { it.id }.toSet(), tools.chosen)
        assertTrue(tools.lift(Point.ZERO))
        tools.carry(Point(520_000, 0))
        tools.letGo(plain)
        assertEquals(Point(500_000, 0), part.footprint.pads.single().at)
        tools.turn()
        tools.mirror()
        assertEquals(Point(500_000, 0), part.footprint.pads.single().at)
        tools.delete()
        assertTrue(part.footprint.pads.isEmpty())
        assertTrue(tools.drawing.triangles(emptySet(), tools.showing).corners().isNotEmpty())
    }

    @Test
    fun rowsOfPadsAreChangedAsAWhole() {
        val part = new()
        val tools = part.footprintTools
        fun places() = part.footprint.pads.associate { it.number to it.at }
        part.pressed(
            FootprintPen.PAD,
            listOf(Point(-2_000_000, 0), Point(-2_000_000, 2_000_000), Point(2_000_000, 2_000_000), Point(2_000_000, 0)),
        )
        tools.chosen = setOf(part.footprint.pads.first().id)
        assertNull(tools.rows.chosen)
        tools.rows.choose()
        val grid = assertNotNull(tools.rows.chosen)
        assertEquals(2 to 2, grid.columns to grid.rows)
        tools.rows.space(grid, Point(6_000_000, 1_000_000))
        assertEquals(Point(-3_000_000, 500_000), places()["1"])
        tools.rows.count(tools.rows.chosen!!, 2, 4)
        assertEquals(8, part.footprint.pads.size)
        val corners = places()
        assertEquals(listOf(-3_000_000, -3_000_000, 3_000_000, 3_000_000), listOf("1", "4", "5", "8").map { corners.getValue(it).x })
        assertEquals(corners.getValue("1").y, corners.getValue("8").y)
        assertEquals(8, assertNotNull(tools.rows.chosen).pads.size)
        tools.rows.count(tools.rows.chosen!!, 1, 4)
        assertEquals(setOf("1", "2", "3", "4"), places().keys)
        tools.rows.count(tools.rows.chosen!!, 1, 1)
        tools.rows.choose()
        assertEquals(1, part.footprint.pads.size)
    }

    @Test
    fun onePadBecomesARowAndStaysWhereItIs() {
        val part = new()
        val tools = part.footprintTools
        part.pressed(FootprintPen.PAD, listOf(Point(1_000_000, 2_000_000)))
        val first = part.footprint.pads.single()
        tools.chosen = setOf(first.id)
        assertTrue(tools.rows.canBegin)
        tools.rows.begin(isAcross = true)
        val (left, right) = part.footprint.pads.sortedBy { it.at.x }
        assertEquals(first.id to first.at, left.id to left.at)
        assertEquals("2", right.number)
        assertEquals(left.at.y, right.at.y)
        assertEquals(2, assertNotNull(tools.rows.chosen).columns)
        part.undo.undo()
        assertEquals(1, part.footprint.pads.size)
    }

    @Test
    fun aRowThatWasMadeStaysOneBesideAnotherPad() {
        val part = new()
        val tools = part.footprintTools
        part.pressed(FootprintPen.PAD, listOf(Point.ZERO, Point(50_000_000, 0)))
        tools.chosen = setOf(part.footprint.pads.minBy { it.at.x }.id)
        tools.rows.begin(isAcross = true)
        val row = assertNotNull(tools.rows.chosen)
        tools.rows.count(row, 3, 1)
        assertEquals(3, assertNotNull(tools.rows.chosen).columns)
        assertEquals(4, part.footprint.pads.size)
    }

    @Test
    fun boxesCirclesAndArcsAreDrawnByTheirPlaces() {
        val part = new()
        val (left, right) = Point(-1_000_000, 0) to Point(1_000_000, 0)
        part.pressed(FootprintPen.BOX, listOf(Point(-2_000_000, -1_000_000), Point(2_000_000, 1_000_000)))
        part.pressed(FootprintPen.CIRCLE, listOf(Point.ZERO, right))
        for (top in listOf(1_000_000, -1_000_000)) part.pressed(FootprintPen.ARC_THROUGH, listOf(left, right, Point(0, top)))
        part.pressed(FootprintPen.ARC_THROUGH, listOf(left, right, Point.ZERO))
        val figures = part.footprint.drawings.map { assertIs<BoardShape>(it).graphic.figure }
        assertEquals(7, figures.size, "A rectangle is four lines")
        assertEquals(1_000_000, assertIs<Figure.Circle>(figures[4]).radius)
        assertEquals(listOf(1_000_000, -1_000_000), figures.drop(5).map { assertIs<Figure.Arc>(it).mid.y })
        part.pressed(FootprintPen.ARC_THROUGH, listOf(left, right))
        part.footprintTools.hover(Point(0, 1_000_000))
        val way = part.footprintTools.sketcher.figures.single().path()
        assertTrue(way.any { it.y > 990_000 })
        assertTrue(way.none { it.y < -10_000 })
    }

    @Test
    fun aNewFootprintIsSavedWithItsPart() = runTest {
        val part = new()
        part.pressed(FootprintPen.PAD, listOf(Point.ZERO))
        assertEquals(SaveOutcome.Saved, part.saveAndWait())
        assertTrue(!part.dirty)
        val saved = PartLibraries.ofFiles(design.project)
        val id = saved.footprints.keys.single()
        assertEquals("Chip", id.name)
        assertEquals("$id", saved.symbols.values.single().usualFootprint)
        assertEquals(1, saved.footprints.getValue(id).pads.size)
        part.change("Rename", part.footprint.copy(source = LibraryId("", " ")))
        assertIs<SaveOutcome.NotSaved>(part.saveAndWait())
    }

    @Test
    fun boardsFollowAFootprintThatIsSaved() = runTest {
        val design = SmallDesign.document()
        design.shelf.take(design.project)
        val board = design.project.head.boards.first()
        val old = design.project.readBoard(board).all<Footprint>().first { it.source.name == "J1" }
        PartDocument.openFootprint(design, old.source, null)
        val part = design.parts.single()
        assertEquals(1, part.footprint.pads.size)
        assertTrue(!part.dirty)
        part.pressed(FootprintPen.PAD, listOf(Point(0, 2_000_000)))
        assertTrue(part.dirty)
        assertEquals(SaveOutcome.Saved, part.saveAndWait())
        val parts = design.project.readBoard(board).all<Footprint>().toList()
        val new = parts.first { it.id == old.id }
        assertEquals(2, new.pads.size)
        assertEquals(old.at, new.at)
        assertEquals(old.pads.single().net, new.pads.first { it.number == "1" }.net, "net")
        assertEquals(3, parts.size, "parts")
        assertTrue(parts.filter { it.id != old.id }.all { it.pads.size == 1 })
    }

    @Test
    fun aPartIsSavedInALibraryOnTheComputer() = runTest {
        val place = systemFiles.temporaryDirectory("parts")
        try {
            val home = PartHome("Shared", place.text)
            val rows = listOf(LibraryTable.Row("Shared", place.text))
            design.change("Add", design.project.withLibraries(listOf(LibraryTable(LibraryTable.Kind.SYMBOLS, rows))))
            val part = new(home = home)
            part.pressed(FootprintPen.PAD, listOf(Point.ZERO))
            assertEquals(SaveOutcome.Saved, part.saveAndWait())
            part.change("Rename", part.symbol.copy(id = part.symbol.id.copy(name = "Other")))
            part.pressed(FootprintPen.PAD, listOf(Point(0, 2_000_000)))
            assertEquals(SaveOutcome.Saved, part.saveAndWait())
            design.shelf.look()
            design.shelf.take(design.project)
            val library = assertNotNull(design.shelf.libraries).first { it.kind == PartLibrary.Kind.COMPUTER }
            val symbol = library.parts.symbols.values.single()
            assertEquals("Other", symbol.name)
            val id = assertNotNull(LibraryId.parse(symbol.field(FieldKind.FOOTPRINT)!!.text))
            assertEquals(2, assertNotNull(design.shelf.footprint(id)).pads.size)
        } finally {
            deleteAll(place)
        }
    }

    @Test
    fun anEmptyDirectoryIsANewLibrary() = runTest {
        val place = systemFiles.temporaryDirectory("parts")
        try {
            val empty = place.resolve("Mine").also { systemFiles.makeDirectories(it) }
            val other = place.resolve("Other").also { systemFiles.makeDirectories(it) }
            systemFiles.write(other.resolve("notes.txt"), "notes".encodeToByteArray())
            design.shelf.take(design.project)
            assertNull(design.shelf.add(empty))
            assertEquals("There are no parts in Other", design.shelf.add(other))
            design.shelf.take(design.project)
            val library = assertNotNull(design.shelf.libraries).first { it.kind == PartLibrary.Kind.COMPUTER }
            assertEquals("Mine", library.name)
            val part = new(home = library.home)
            assertEquals(SaveOutcome.Saved, part.saveAndWait())
            assertEquals(listOf("Mine.kicad_sym"), systemFiles.entries(empty).map { it.path.name })
        } finally {
            deleteAll(place)
        }
    }

    @Test
    fun aFileOfSymbolsTakesNoFootprint() = runTest {
        val place = systemFiles.temporaryDirectory("parts")
        try {
            val file: FilePath = place.resolve("Shared.kicad_sym")
            systemFiles.write(file, "(kicad_symbol_lib (version 20241209) (generator \"x\"))".encodeToByteArray())
            val part = new(home = PartHome("Shared", file.text))
            assertEquals(SaveOutcome.Saved, part.saveAndWait())
            part.pressed(FootprintPen.PAD, listOf(Point.ZERO))
            assertIs<SaveOutcome.NotSaved>(part.saveAndWait())
        } finally {
            deleteAll(place)
        }
    }

    private suspend fun deleteAll(place: FilePath) {
        if (systemFiles.kind(place) == FileKind.DIRECTORY) systemFiles.entries(place).forEach { deleteAll(it.path) }
        systemFiles.delete(place)
    }
}
