package dittotrace.app

import dittotrace.export.ExportKind
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class PrintDialogTest {
    private suspend fun kinds(asked: Exporting): Set<ExportKind> {
        asked.read()
        asked.lookAhead()
        assertEquals(0, asked.problems.asked, "Paper needs no check of the board")
        assertEquals(1, assertNotNull(asked.plan).files.size)
        return asked.kinds
    }

    @Test
    fun theSideInTheViewIsPrinted() = runTest {
        val design = Sample.entries.first().open(null)
        assertEquals(setOf(ExportKind.LAYERS_PDF), kinds(toPrint(design)))
        design.side = DesignDocument.Side.SCHEMATIC
        assertEquals(setOf(ExportKind.SCHEMATIC_PDF), kinds(toPrint(design)))
    }

    @Test
    fun aDesignWithoutABoardHasItsSheets() = runTest {
        assertEquals(setOf(ExportKind.SCHEMATIC_PDF), kinds(toPrint(DesignType.untitled())))
    }
}
