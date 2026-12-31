package dittotrace.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PartsFieldTest {
    @Test
    fun aNewFieldIsAColumnThatNoOtherIsCalled() {
        val table = DesignType.untitled().partsTable
        assertNull(table.fieldProblem("Height"))
        listOf("value", "Footprint", "MPN", "lcsc").forEach { assertNotNull(table.fieldProblem(it), it) }
        table.turn("Height")
        assertEquals(listOf("Height"), table.columns)
        assertNotNull(table.fieldProblem("height "))
    }
}
