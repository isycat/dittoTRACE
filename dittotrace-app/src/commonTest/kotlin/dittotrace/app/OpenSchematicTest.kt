package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.board.edited
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.project.withBoard
import dittotrace.project.withSchematic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class OpenSchematicTest {
    private val project = Sample.entries.first().open(null).project
    private val before = assertNotNull(OpenSchematic.of(project))

    /** It takes seconds to draw the sheets of a large design. */
    @Test
    fun anEditOfTheBoardLeavesTheSheetsAsTheyAre() {
        val place = project.head.boards.first()
        val board = project.readBoard(place)
        val part = board.all<Footprint>().first()
        val without = board.edited { remove(checkNotNull(board.handles[part.id])) }
        assertSame(before, OpenSchematic.of(project.withBoard(place, without, filled = false), before))
    }

    @Test
    fun anotherSchematicIsReadAnew() {
        val schematic = before.schematic
        val symbol = DittoParts.libraries.symbols.getValue(LibraryId(DittoParts.NAME, "Resistor"))
        val more = assertNotNull(NewOnSheet(schematic, schematic.files.keys.first()).symbol(symbol, Point.ZERO).schematic)
        val after = assertNotNull(OpenSchematic.of(project.withSchematic(more), before))
        assertNotSame(before, after)
        assertEquals(before.parts.values.sumOf { it.size } + 1, after.parts.values.sumOf { it.size })
    }
}
