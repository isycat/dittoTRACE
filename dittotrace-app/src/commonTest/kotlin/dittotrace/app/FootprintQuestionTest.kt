package dittotrace.app

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FootprintQuestionTest {
    private val design = Sample.entries.first().open(null)
    private val question = design.footprintQuestion
    private val resistor get() = design.partsTable.parts.first { it.reference.startsWith("R") }

    @Test
    fun aPartWithoutAFootprintIsAskedAboutUntilItIsAnsweredFor() = runTest {
        assertTrue(design.toPlace.lacking().isEmpty())
        PartsEdits(design, listOf(resistor)).setFootprint("")
        question.ask(design.toPlace.lacking())
        val asked = checkNotNull(question.asked)
        assertEquals(resistor.reference, asked.reference)
        assertEquals(2, question.pinCount(asked))
        val id = dittotrace.model.LibraryId("Resistors", "R_0402")
        question.choose(asked, id)
        assertEquals("$id", resistor.footprint)
        assertNull(question.asked)
    }

    @Test
    fun aPartCanBeLeftOff() {
        PartsEdits(design, listOf(resistor)).setFootprint("")
        question.ask(design.toPlace.lacking())
        question.leaveOff(checkNotNull(question.asked))
        assertNull(question.asked)
        assertTrue(design.toPlace.lacking().isEmpty())
        design.undo.undo()
        assertEquals(1, design.toPlace.lacking().size)
    }
}
