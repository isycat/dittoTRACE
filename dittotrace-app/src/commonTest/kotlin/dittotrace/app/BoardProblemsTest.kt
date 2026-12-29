package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.board.TrackSegment
import dittotrace.board.edited
import dittotrace.board.rules.BoardCheck
import dittotrace.geometry.Point
import dittotrace.geometry.Transform
import dittotrace.model.Layer
import dittotrace.model.LibraryId
import dittotrace.model.Severity
import dittotrace.model.Uuid
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A track of the net A runs 0.1 mm beside the pad of B. */
class BoardProblemsTest {
    private val document = SmallDesign.document().also { document ->
        val open = OpenBoard.of(document.project, checkNotNull(document.board))
        document.take(open, document.project)
        val board = open.view.board
        val y = SmallDesign.MIDDLE - PAD_HALF - GAP - WIDTH / 2
        val track = TrackSegment(
            id = Uuid.ofName("track"),
            start = Point(SmallDesign.LEFT, y),
            end = Point(SmallDesign.RIGHT, y),
            width = WIDTH,
            layer = Layer.FRONT_COPPER,
            net = checkNotNull(board.nets.find("/A")),
        )
        document.tools.choice.keep("Track", board.edited { add(track) })
    }
    private val problems = document.problems

    private suspend fun check() {
        val open = checkNotNull(document.openBoard)
        problems.checkOn(open.filled() ?: open)
    }

    private val tooClose get() = problems.all.find { it.check == BoardCheck.CLEARANCE }

    @Test
    fun aProblemIsNamedAndMended() = runTest {
        check()
        assertTrue(problems.all.isEmpty(), "Nothing is checked before it is asked for")
        problems.check()
        check()
        val problem = assertNotNull(tooClose)
        assertEquals("0.1 mm, needs 0.2", problem.label)
        assertEquals("Default, clearance", problem.shortfall?.rule)
        problems.choose(problem)
        problems.findFix()
        val fix = assertNotNull(problems.fix)
        assertEquals("Part 0.105 mm down" to "Move it", fix.inWords(checkNotNull(document.openBoard).view.board, problem))
        problems.mend()
        check()
        assertNull(tooClose)
        assertTrue(checkNotNull(document.openBoard).view.board.all<TrackSegment>().any())
    }

    @Test
    fun aProblemThatIsAllowedStaysAway() = runTest {
        problems.check()
        check()
        problems.choose(assertNotNull(tooClose))
        problems.allow()
        document.take(OpenBoard.of(document.project, checkNotNull(document.board)), document.project)
        check()
        assertNull(tooClose)
    }

    /** The faults of a design with [parts] on its board, by what is wrong. */
    private suspend fun faultsOf(vararg parts: Footprint): List<Pair<BoardCheck, Severity>> {
        val document = SmallDesign.document(SmallDesign.board().edited { parts.forEach(::add) })
        val open = OpenBoard.of(document.project, checkNotNull(document.board))
        document.take(open, document.project)
        document.problems.check()
        document.problems.checkOn(open.filled() ?: open)
        return document.problems.all.filter { it.check != BoardCheck.UNCONNECTED }.map { it.check to it.severity }
    }

    @Test
    fun aFootprintIsComparedWithItsLibrary() = runTest {
        val library = DittoParts.libraries.footprints.getValue(LibraryId(DittoParts.NAME, "0603"))
        val placed = library.copy(id = Uuid.ofName("part"), transform = Transform(Point(SmallDesign.LEFT, SmallDesign.MIDDLE / 2)))
        val changed = placed.copy(pads = placed.pads.map { it.copy(at = it.at + Point(GAP, 0)) })
        assertEquals(emptyList(), faultsOf(placed))
        assertEquals(listOf(BoardCheck.DIFFERS_FROM_LIBRARY to Severity.WARNING), faultsOf(changed))
        assertEquals(emptyList(), faultsOf(changed.copy(source = LibraryId("Elsewhere", "0603"))), "Nothing to compare it with")
        val unknown = changed.copy(source = LibraryId(DittoParts.NAME, "None"))
        assertEquals(listOf(BoardCheck.NOT_IN_LIBRARY to Severity.WARNING), faultsOf(unknown))
    }

    @Test
    fun partsThatOverlapOnTheBackAreAnError() = runTest {
        val parts = SmallDesign.board(OVERLAPPING).all<Footprint>().toList().toTypedArray()
        assertEquals(listOf(BoardCheck.COURTYARDS_OVERLAP to Severity.ERROR), faultsOf(*parts))
    }

    @Test
    fun theSamplesAreAsTheirLibrariesAre() = runTest {
        for (sample in Sample.entries) {
            val document = sample.open(null)
            val open = OpenBoard.of(document.project, checkNotNull(document.board))
            document.take(open, document.project)
            document.problems.check()
            document.problems.checkOn(open.filled() ?: open)
            assertEquals(emptyList(), document.problems.all.map { it.text }, sample.title)
        }
    }

    private companion object {
        const val PAD_HALF = 500_000
        const val GAP = 100_000
        const val WIDTH = 200_000

        private fun onTheBack(name: String, x: Int) =
            """(footprint "Elsewhere:$name" (layer "B.Cu") (uuid "11111111-1111-4111-8111-1111111110$x")
            (at $x 15) (fp_rect (start -3 -1) (end 3 1) (stroke (width 0.05) (type solid)) (fill none) (layer "B.CrtYd")
            (uuid "11111111-1111-4111-8111-1111111120$x")))"""

        /** Two parts on the back that stand 1 mm in each other's room. */
        val OVERLAPPING = """(kicad_pcb (version 20241229) (generator "pcbnew") (general (thickness 1.6)) (paper "A4")
            (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (25 "Edge.Cuts" user) (29 "B.CrtYd" user))
            ${onTheBack("One", 10)} ${onTheBack("Two", 15)})"""
    }
}
