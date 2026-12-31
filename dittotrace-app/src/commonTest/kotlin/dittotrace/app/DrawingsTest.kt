package dittotrace.app

import dittotrace.board.Dimension
import dittotrace.board.DrillMap
import dittotrace.board.GeneratedTable
import dittotrace.board.TableUnit
import dittotrace.board.tables.withTableChanged
import dittotrace.geometry.Point
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DrawingsTest {
    private val document = SmallDesign.document().also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }
    private val drawings = document.drawings
    private val board get() = checkNotNull(document.openBoard).view.board

    private fun table() = board.all<GeneratedTable>().single()

    private fun texts() = table().body.cells.map { it.box.content.text }.chunked(table().body.columnCount)

    private fun fill() = checkNotNull(document.openBoard).filled()?.let { document.take(it, document.project) }

    @Test
    fun aTableStandsBesideTheBoardWithItsTitle() {
        assertTrue(!drawings.isShown)
        drawings.add(DrawingKind.LAYERS)
        assertTrue(drawings.isShown)
        assertEquals(listOf("Front copper", "Copper", "0.035 mm"), texts()[1])
        assertEquals(DrawingKind.LAYERS, drawings.chosen)
        assertEquals(2, document.tools.choice.items.size, "The table and its title")
        assertNotNull(drawings.table)
        assertTrue(table().body.cells.all { it.box.outline.let { o -> (o as dittotrace.drawing.Figure.Rectangle).start.x > 40_000_000 } })
        drawings.add(DrawingKind.NOTES)
        assertEquals(setOf(DrawingKind.LAYERS, DrawingKind.NOTES), drawings.found.keys)
        drawings.remove(DrawingKind.LAYERS)
        assertEquals(setOf(DrawingKind.NOTES), drawings.found.keys)
        document.undo.undo()
        document.undo.undo()
        document.undo.undo()
        assertTrue(!document.dirty)
    }

    @Test
    fun theDrillTableFollowsTheHoles() {
        drawings.add(DrawingKind.HOLES)
        assertEquals(1, texts().size, "There are no holes yet")
        document.keepNew(
            "Hole",
            checkNotNull(
                NewThings(checkNotNull(document.openBoard), dittotrace.model.Layer.FRONT_COPPER, null)
                    .put(PutKind.HOLE, listOf(Point(5_000_000, 5_000_000))).board,
            ),
        )
        fill()
        assertEquals(listOf("", "3.2 mm", "1", "Bare"), texts()[1])
        assertEquals(1, checkNotNull(document.openBoard).signs(emptySet()).size)
        val handle = drawings.found.getValue(DrawingKind.HOLES).single { board.items[it] is GeneratedTable }
        val inch = checkNotNull(document.openBoard).rules.facts.withTableChanged(handle) { it.copy(unit = TableUnit.INCH) }
        document.tools.choice.keep("Inch", checkNotNull(inch))
        assertEquals("0.126 inch", texts()[1][1])
        document.tools.choice.keep("Signs", board.edited { add(DrillMap(dittotrace.model.Uuid.random(), dittotrace.model.Layer.DRAWINGS)) })
        assertEquals(2, checkNotNull(document.openBoard).signs(emptySet()).size)
        drawings.show(setOf(DrawingKind.HOLES), isShown = false)
        assertEquals(0, checkNotNull(document.openBoard).signs(drawings.away).size)
    }

    @Test
    fun sizesAreThoseOfTheOutline() {
        drawings.add(DrawingKind.SIZES)
        val ends = board.all<Dimension>().map { it.end - it.start }.toSet()
        assertEquals(setOf(Point(40_000_000, 0), Point(0, 20_000_000)), ends)
        assertEquals("Sizes", drawings.chosen?.title)
    }
}
