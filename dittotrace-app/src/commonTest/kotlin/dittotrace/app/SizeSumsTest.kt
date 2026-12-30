package dittotrace.app

import com.isycat.compose.ditto.Measure
import dittotrace.board.Constraint
import dittotrace.model.Uuid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SizeSumsTest {
    private fun kept(text: String) = keptSum(text, Measure.Millimetres)

    @Test
    fun aNumberByItselfIsNoSum() {
        for (text in listOf("20", " 20 mm", "-3.5", ".5mm")) assertNull(kept(text), text)
    }

    @Test
    fun numbersWithoutAUnitGetTheFieldsOwn() {
        assertEquals("20 mm + 4 mm", kept("20+4"))
        assertEquals("10 mm * 2", kept("10*2"))
        assertEquals("2 mm * (3 + 4)", kept("2*(3+4)"))
        assertEquals("(3 mm + 4 mm) / 2", kept("(3+4)/2"))
        assertEquals("30° / 2", keptSum("30/2", Measure.Degrees))
    }

    @Test
    fun whatIsAddedToAMeasuredNumberIsMeasuredToo() {
        assertEquals("1 in + 2 mm", kept("1in+2"))
        assertEquals("1in/2", kept("1in/2"))
        assertEquals("1in", kept("1in"))
        assertEquals("sqrt(16)", kept("sqrt(16)"))
    }

    @Test
    fun aSumIsForgottenOnceTheSizeIsAnother() {
        val size = Constraint(Uuid.random(), Constraint.Kind.FIXED_LENGTH, emptyList(), 24e6).withSum("20 mm + 4 mm")
        assertEquals("20 mm + 4 mm", size.sum)
        assertNull(size.copy(value = 25e6).sum)
        assertNull(size.withSum(null).sum)
    }
}
