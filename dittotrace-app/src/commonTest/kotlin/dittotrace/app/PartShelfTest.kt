package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.project.Project
import dittotrace.project.withBoard
import dittotrace.project.withNewBoard
import dittotrace.project.withSchematic
import dittotrace.schematic.LibrarySymbol
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PartShelfTest {
    private val resistor = LibraryId(DittoParts.NAME, "Resistor")

    @Test
    fun aNewDesignHasPartsAndTheirFootprints() = runTest {
        val document = DesignType.untitled()
        document.shelf.take(document.project)
        val parts = document.shelf.all
        assertTrue(parts.symbols.size > 20)
        for (id in parts.symbols.keys) {
            val usual = parts.symbols.getValue(id).usualFootprint ?: continue
            assertTrue(parts.footprintsFor(id).first() in parts.footprints, "$id has no $usual")
        }
        assertEquals(resistor, parts.search("resistor").first().id)
        assertEquals("resistor", parts.search("resistor").first().kindWord)
    }

    @Test
    fun aPartThatIsNewerInItsLibraryIsFoundAndTakenOver() {
        val symbol = DittoParts.libraries.symbols.getValue(resistor)
        val renamed = symbol.copy(
            items = symbol.items.map {
                if (it is dittotrace.schematic.LibraryPin &&
                    it.number == "2"
                ) {
                    it.copy(name = "END")
                } else {
                    it
                }
            },
        )
        val footprint = DittoParts.libraries.footprints.getValue(LibraryId(DittoParts.NAME, "0603"))
        val moved = footprint.copy(pads = footprint.pads.map { it.copy(at = it.at + Point(100_000, 0)) })
        val project = design(symbol, footprint)
        assertEquals(emptyList(), NewerPart.of(project, DittoParts.libraries).map { it.about })

        val libraries = PartLibraries(mapOf(resistor to renamed), mapOf(footprint.source to moved))
        val newer = NewerPart.of(project, libraries)
        assertEquals(setOf("Symbol changed, pin 2 renamed", "Footprint changed, 2 pads moved"), newer.map { it.about }.toSet())
        assertEquals(emptyList(), NewerPart.of(NewerPart.update(project, newer), libraries).map { it.about })
    }

    @Test
    fun aPartOnTheBoardIsComparedWithItsLibraryAndUpdated() = runTest {
        val library = DittoParts.libraries.footprints.getValue(LibraryId(DittoParts.NAME, "0603"))
        val old = library.copy(pads = library.pads.map { it.copy(at = it.at + Point(100_000, 0)) })
        val project = design(DittoParts.libraries.symbols.getValue(resistor), old)
        val document = DesignDocument(FilePath.of("/small.dittotrace"), project, untitled = false)
        document.take(OpenBoard.of(project, checkNotNull(document.board)), project)
        fun part() = checkNotNull(document.openBoard).view.board.items.run {
            var found = -1
            forEach { handle, item -> if ((item as? Footprint)?.source == old.source) found = handle }
            found
        }
        document.tools.choice.choose(setOf(part()))
        document.tools.jobs.library(isUpdate = false)
        val job = document.tools.job as LibraryJob
        job.work()
        assertEquals(listOf("2 pads moved"), job.found?.single()?.changes)
        job.cancel()
        document.tools.jobs.library(isUpdate = true)
        document.tools.job?.work()
        assertEquals(null, document.tools.job)
        document.tools.jobs.library(isUpdate = false)
        val after = document.tools.job as LibraryJob
        after.work()
        assertTrue(after.nothing.orEmpty().endsWith("as in the library"))
    }

    @Test
    fun namesInARowAreSaidShortly() {
        assertEquals("R1 to R4", NewerPart.inShort(listOf("R1", "R2", "R3", "R4")))
        assertEquals("R1, R3", NewerPart.inShort(listOf("R1", "R3")))
        assertEquals("C1, C3, C5 and 2 more", NewerPart.inShort(listOf("C1", "C3", "C5", "C7", "C9")))
    }

    private fun design(symbol: LibrarySymbol, footprint: Footprint): Project {
        val empty = emptySchematic()
        val schematic = checkNotNull(NewOnSheet(empty, empty.files.keys.single()).symbol(symbol, Point.ZERO).schematic)
        val project = Project.empty("Small").withSchematic(schematic).withNewBoard("Board")
        val board = SmallDesign.board().run { copy(items = items.edited { add(footprint) }) }
        return project.withBoard(project.head.boards.single(), board)
    }
}
