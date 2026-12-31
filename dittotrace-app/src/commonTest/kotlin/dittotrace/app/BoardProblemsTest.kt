package dittotrace.app

import dittotrace.board.TrackSegment
import dittotrace.board.edited
import dittotrace.board.rules.BoardCheck
import dittotrace.geometry.Point
import dittotrace.model.Layer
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

    private companion object {
        const val PAD_HALF = 500_000
        const val GAP = 100_000
        const val WIDTH = 200_000
    }
}
