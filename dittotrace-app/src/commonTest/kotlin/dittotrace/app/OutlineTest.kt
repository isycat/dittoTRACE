package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Footprint
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.netlist.NetlistPart
import dittotrace.project.withSchematic
import dittotrace.schematic.SymbolOrientation
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutlineTest {
    private val document = DesignType.untitled()
    private val tools = document.tools
    private val board: Board get() = checkNotNull(document.openBoard).view.board
    private val press = Pressing(adds = false, next = false)

    init {
        repeat(PARTS) { addPart("Resistor") }
        addPart("Capacitor")
        document.startBoard()
        read()
        document.sight.eye = dittotrace.painting.FlatEye.around(dittotrace.geometry.Box(0, 0, SIDE, SIDE), 100, 100, false)
    }

    private fun read() = document.take(OpenBoard.of(document.project, checkNotNull(document.board)), document.project)

    private fun addPart(name: String) {
        val libraries = DittoParts.libraries
        val schematic = checkNotNull(document.project.loadSchematic())
        val symbol = libraries.symbols.values.first { it.id.name.startsWith(name) }
        val footprint = libraries.footprints.keys.first { it.name == "0402" }
        val at = Point(0, 0)
        val made = NewOnSheet(schematic, schematic.files.keys.first()).symbol(symbol, at, SymbolOrientation.TURN_0, "$footprint")
        document.change("Add", document.project.withSchematic(checkNotNull(made.schematic)))
    }

    private fun draw(from: Point, to: Point) {
        document.sight.snaps = Snaps(grid = false, pads = false, tracks = false, lines = false)
        tools.press(from, press)
        tools.press(to, press)
        read()
    }

    @Test
    fun theFirstBoardStartsWithItsOutline() {
        assertEquals(PutKind.RECTANGLE, tools.put?.kind)
        // Away from the origin, which would hold its corner.
        draw(Point(SIDE, SIDE), Point(2 * SIDE, SIDE + SIDE / 2))
        val shape = assertNotNull(tools.shapes.shape)
        assertEquals(Layer.EDGE_CUTS, shape.layer)
        assertTrue(tools.shapes.ties.isEmpty(), "It can be pulled until a size is typed")
        tools.shapes.tie(ShapeTie.entries.toSet())
        assertEquals(listOf(60.0, 30.0), tools.sketcher.shown.sizes.map { it.value })
        tools.shapes.resize(SIDE / 2, SIDE / 2)
        val figure = tools.shapes.shape?.figure as Figure.Rectangle
        assertEquals(Point(SIDE + SIDE / 4, SIDE), figure.start, "The middle stays")
        assertTrue(board.all<Constraint>().all { it.value == SIDE / 2.0 })
        tools.shapes.tie(emptySet())
        assertTrue(board.all<Constraint>().none())
        tools.shapes.resize(SIDE, SIDE)
        assertEquals(figure.start, (tools.shapes.shape?.figure as Figure.Rectangle).start, "The corner stays")
    }

    @Test
    fun aShapeWithinTheOutlineCanBeCutOut() {
        draw(Point(0, 0), Point(SIDE, SIDE))
        assertTrue(!tools.shapes.isCut)
        document.sight.layer = Layer.FRONT_COPPER
        tools.take(PutKind.CIRCLE)
        draw(Point(SIDE / 2, SIDE / 2), Point(SIDE / 2 + SIDE / 10, SIDE / 2))
        assertEquals(Layer.FRONT_SILK, tools.shapes.shape?.layer)
        tools.shapes.cut(true)
        assertTrue(tools.shapes.isCut)
        tools.shapes.cut(false)
        assertEquals(1, board.all<BoardShape>().count { it.layer == Layer.EDGE_CUTS })
    }

    private fun waiting(): List<NetlistPart> {
        runTest {
            document.shelf.take(document.project)
            document.toPlace.look(checkNotNull(document.openBoard))
        }
        return document.toPlace.waiting
    }

    @Test
    fun partsOfTheSchematicWaitUntilTheyArePlaced() {
        val parts = waiting()
        assertEquals(PARTS + 1, parts.size)
        val rows = placeRows(parts, "", setOf(PartKind.CAPACITOR))
        assertEquals(
            listOf("Resistors" to "2", "Capacitors" to "1", "C1" to parts.first { it.reference == "C1" }.value),
            rows.map {
                it.name to
                    it.detail
            },
        )
        tools.putAway()
        document.toPlace.take(listOf(parts.first()))
        assertTrue(tools.choice.isInHand)
        tools.choice.putBack()
        assertTrue(board.all<Footprint>().none() || document.openBoard?.project !== document.project)
        read()
        assertTrue(board.all<Footprint>().none())
        document.toPlace.take(listOf(parts.first()))
        val target = Point(SIDE / 4, SIDE / 4)
        document.sight.snaps = Snaps(grid = false, pads = false, tracks = false, lines = false)
        tools.hover(target)
        tools.press(target, press)
        assertEquals(target, board.all<Footprint>().single().at)
        document.undo.undo()
        assertNotNull(document.boardsBefore.of(document.project, checkNotNull(document.board)), "What was read is kept")
        read()
        assertTrue(board.all<Footprint>().none(), "Placing is one step")
        document.undo.redo()
        read()
        assertEquals(PARTS, waiting().size)
        document.toPlace.take(waiting())
        tools.press(target, press)
        assertEquals(PARTS + 1, board.all<Footprint>().count())
        assertNull(tools.choice.refusal)
    }

    private companion object {
        const val PARTS = 2
        const val SIDE = 60_000_000
    }
}
