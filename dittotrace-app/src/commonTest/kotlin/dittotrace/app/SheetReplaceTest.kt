package dittotrace.app

import dittotrace.geometry.Point
import dittotrace.schematic.Label
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SheetReplaceTest {
    private val document = DesignType.untitled()
    private val tools = document.sheetTools
    private val job = tools.replace
    private val press = Pressing(adds = false, next = false)

    @Test
    fun whatIsTickedIsReplacedInOneStep() = runTest {
        for ((i, name) in listOf("SPI_D0", "SPI_D0", "SPI_D1", "CLOCK").withIndex()) putName(name, i)
        tools.startReplace()
        job.wanted = "spi_d"
        job.new = "FLASH_D"
        job.look(look().schematic)
        assertEquals(listOf("SPI_D0" to "2 names on Sheet 1", "SPI_D1" to "1 name on Sheet 1"), job.rows.map { it.text to it.about })
        assertEquals(3, job.count)
        assertEquals("3 found on 1 sheet", job.status)
        assertEquals(3, job.marksOn(document.sheets.shown!!.view.path).size)
        job.turn("SPI_D1", isTaken = false)
        assertEquals(2, job.count)
        job.replace()
        assertEquals(listOf("CLOCK", "FLASH_D0", "FLASH_D0", "SPI_D1"), names())
        assertTrue(!job.isOpen)
        document.undo.undo()
        assertEquals(listOf("CLOCK", "SPI_D0", "SPI_D0", "SPI_D1"), names())
    }

    @Test
    fun onlyTheWantedKindIsFound() = runTest {
        putName("SPI_D0", 0)
        tools.startReplace()
        job.wanted = "SPI"
        assertNull(job.status.takeIf { job.wanted.isEmpty() })
        job.kind = WordKind.VALUE
        job.look(look().schematic)
        assertEquals("Nothing found", job.status)
        job.kind = WordKind.NAME
        job.look(look().schematic)
        assertEquals(1, job.count)
    }

    private fun putName(name: String, row: Int) {
        look()
        tools.take(SheetKind.NAME)
        tools.press(Point(8 * PITCH, (4 + 4 * row) * PITCH), press)
        tools.names.write(name)
        tools.putAway()
    }

    private fun names(): List<String> = look().schematic.run { fileAt(hierarchy.places.first())!! }
        .items.items.filterIsInstance<Label>().map { it.text }.sorted()

    private fun look(): OpenSchematic {
        val open = OpenSchematic.of(document.project)!!
        document.sheets.nets = open
        document.sheets.read = open.sheet(open.placeShown(document.sheets)!!.path)
        document.sheets.trial = null
        return open
    }
}
