package dittotrace.app

import dittotrace.model.LibraryId
import dittotrace.project.withNewBoard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The window can remember the steps of what was closed, so they are not to have the design any more. */
class ClosingTest {
    private val design = SmallDesign.document()

    @Test
    fun closedDesignHasNoSteps() {
        design.change("Add", design.project.withNewBoard("Other"))
        assertEquals(1, design.undo.history.size)
        design.close()
        assertTrue(design.undo.history.isEmpty())
        assertNull(design.lastEdit)
        assertTrue(design.dirty)
    }

    @Test
    fun closedPartHasNoSteps() {
        val part = PartDocument(design, NewInSymbol.part(LibraryId("x", "Chip")), design.home, null)
        part.change("Name", part.symbol.copy(id = LibraryId("x", "Other")))
        assertEquals(1, part.undo.history.size)
        part.close()
        assertTrue(part.undo.history.isEmpty())
    }
}
