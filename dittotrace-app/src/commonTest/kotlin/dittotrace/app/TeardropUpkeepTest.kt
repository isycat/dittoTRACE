package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.TrackSegment
import dittotrace.board.Zone
import dittotrace.board.edited
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import dittotrace.project.Project
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TeardropUpkeepTest {
    private val start = Point(SmallDesign.LEFT, SmallDesign.MIDDLE)
    private val document = SmallDesign.document(tracked(SmallDesign.board()))
        .also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }
    private val choice = document.tools.choice
    private val open: OpenBoard get() = checkNotNull(document.openBoard)
    private val board: Board get() = open.view.board

    private fun tracked(board: Board) = board.edited {
        val net = checkNotNull(board.nets.find("/A"))
        for (x in listOf(SmallDesign.LEFT, SmallDesign.RIGHT)) {
            add(TrackSegment(Uuid.random(), Point(x, SmallDesign.MIDDLE), Point(x, 4_000_000), 200_000, Layer.FRONT_COPPER, net))
        }
    }

    private fun Board.teardrops() = all<Zone>().filter { it.teardrop != null }.toList()

    private fun Project.teardrops() = readBoard(head.boards.first()).teardrops()

    private fun partAt(at: Point) = board.items.handles.first { (board.items[it] as? Footprint)?.at == at }

    @Test
    fun teardropsComeAndGoWithTheirSwitchInOneStep() {
        assertEquals(0, board.teardrops().size)
        document.tools.edits.switchTeardrops()
        assertEquals(2, board.teardrops().size)
        assertEquals(2, document.project.teardrops().size, "The design has what is seen")
        document.undo.undo()
        assertEquals(0, document.project.teardrops().size)
        document.undo.redo()
        assertEquals(2, document.project.teardrops().size)
    }

    @Test
    fun switchedOffTheyAreGone() {
        document.tools.edits.switchTeardrops()
        document.tools.edits.switchTeardrops()
        assertEquals(0, board.teardrops().size)
    }

    @Test
    fun withoutTracksThereAreNone() {
        document.tools.edits.switchTeardrops()
        document.tools.trackEdits.takeOut(null)
        assertEquals(0, board.all<TrackSegment>().count())
        assertEquals(0, document.project.teardrops().size)
        document.undo.undo()
        assertEquals(2, document.project.teardrops().size)
    }

    @Test
    fun oneIsWhereItsTrackIs() {
        document.tools.edits.switchTeardrops()
        val other = board.teardrops().single { it.outline!!.outline.box.center.x > SmallDesign.MIDDLE * 2 }
        val before = board.teardrops().single { it.id != other.id }
        val track = board.items.handles.first { (board.items[it] as? TrackSegment)?.start == start }
        choice.keep("Turn", board.edited { set(track, (board.items[track] as TrackSegment).copy(end = Point(4_000_000, start.y))) })
        val after = board.teardrops().single { it.id != other.id }
        assertNotEquals(before.outline!!.outline.box, after.outline!!.outline.box)
        assertTrue(board.teardrops().any { it === other }, "What is far from the edit stays")
    }

    @Test
    fun anEditOfThePagesOfRulesMakesThemToo() {
        val edits = RulesEdits(document)
        edits.change("Change teardrops", checkNotNull(edits.board).withTeardrops(atVias = true, { true }) { it.copy(isOn = true) })
        assertEquals(2, document.project.teardrops().size)
    }

    @Test
    fun whatIsChosenIsOnTheBoard() {
        document.tools.edits.switchTeardrops()
        val gone = board.items.handles.filter { (board.items[it] as? Zone)?.teardrop != null }.toSet()
        document.tools.trackEdits.takeOut(null)
        val part = partAt(start)
        choice.choose(gone + part)
        assertEquals(setOf(part), choice.items)
    }

    @Test
    fun aFileWithoutCopperGetsThemBack() {
        document.tools.edits.switchTeardrops()
        val read = Project.read(document.project.toFile())
        assertEquals(0, read.teardrops().size)
        val there = OpenBoard.of(read, read.head.boards.first())
        assertEquals(2, checkNotNull(there.filled()).project.teardrops().size)
        // The same beside a page.
        val worker = BoardWire.readOrder(there.board.file, BoardWire.order(there))
        val known = BoardWire.readCopper(there, BoardWire.copper(poured(worker.rules)))
        assertEquals(2, known.project.teardrops().size)
        val net = known.view.board.teardrops().map { known.view.board.nets.name(it.net) }.toSet()
        assertEquals(setOf("/A"), net)
    }
}
