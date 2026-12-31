package dittotrace.app

import dittotrace.files.KicadFormat
import dittotrace.project.withChanged
import dittotrace.project.withCopy
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.systemFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KicadExportingTest {
    private val files: FileStore = systemFiles

    /** A design with a second board, Slim, that is locked. */
    private fun twoBoards(): DesignDocument {
        val project = SmallDesign.document().let {
            OpenBoard.of(it.project, it.project.head.boards.single())
        }.let { it.filled() ?: it }.project
        val both = project.withCopy(project.head.boards.single(), "Slim")
        val locked = both.withChanged(both.head.boards.last().copy(isLocked = true))
        return DesignDocument(FilePath.of("/small.dittotrace"), locked, untitled = false)
    }

    private suspend fun looked(design: DesignDocument) = Exporting(design, ExportChoices()).also {
        it.turnTo(ExportPage.KICAD)
        it.lookAhead()
        assertNull(it.kicad.problem)
    }

    @Test
    fun eachBoardIsListedWithItsProjectAndWhatIsLost() = runTest {
        val plan = assertNotNull(looked(twoBoards()).kicad.plan)
        assertEquals(listOf("Board", "Slim"), plan.projects.map { it.name })
        assertEquals("Small.kicad_pro, with the schematic", plan.projects.first().about)
        assertTrue(plan.projects.last().about.endsWith(".kicad_pro, with a copy of the schematic"), plan.projects.last().about)
        assertTrue("Lock on Slim" in plan.lost, "${plan.lost}")
        assertTrue(plan.lost.none { "project of its own" in it })
        assertEquals(2, plan.boardCount)
    }

    @Test
    fun nothingOfAnotherVersionIsTakenForTheOneThatIsChosen() = runTest {
        val asked = looked(twoBoards())
        asked.kicad.choose(KicadFormat.KICAD_10)
        assertNull(asked.kicad.plan)
        asked.lookAhead()
        assertNotNull(asked.kicad.plan)
    }

    @Test
    fun theFilesAreWrittenAndThoseThatAreThereAreAskedAbout() = runTest {
        val home = files.temporaryDirectory("kicad")
        val target = home.resolve("for KiCad")
        val asked = looked(twoBoards())
        val kicad = asked.kicad
        kicad.place.choose(target)
        kicad.place.check()
        assertNull(kicad.place.problem)
        assertEquals(0, kicad.countThere())

        val written = assertNotNull(kicad.plan).exported.files
        for ((path, bytes) in written) files.write(path.split('/').fold(target, FilePath::resolve), bytes)
        assertEquals(written.size, kicad.countThere())
        asked.begin(setOf(Exporting.Question.ERRORS))
        assertEquals(Exporting.Question.REPLACE, asked.question)
        assertEquals(written.size, asked.there)

        val read = readKicad(files, target.resolve("Small.kicad_pro"))
        assertEquals(1, read.project.head.boards.size)

        kicad.place.moveTo(target.resolve("Small.kicad_pro").text)
        kicad.place.check()
        assertNotNull(kicad.place.problem)
    }

    @Test
    fun aDesignWithoutABoardIsOneProject() = runTest {
        val plan = assertNotNull(looked(DesignType.untitled()).kicad.plan)
        assertEquals(1, plan.projects.size)
        assertEquals(0, plan.boardCount)
        assertTrue(plan.lost.isEmpty(), "${plan.lost}")
    }

    @Test
    fun whereNoDirectoryIsWrittenToItIsOneFileThatReplacesNothing() = runTest {
        val design = twoBoards()
        val packed = KicadExporting(design, isPacked = true) { files }
        packed.lookAhead()
        assertNull(packed.whyNotThere)
        assertEquals(0, packed.countThere())
        assertNotNull(packed.run(FilePath.of("/small KiCad.zip")))
        assertEquals("small KiCad.zip", looked(design).file.name)
    }
}
