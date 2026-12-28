package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.geometry.Point
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BoardChoiceTest {
    private val document = SmallDesign.document().also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }
    private val choice = document.tools.choice

    private val left = Point(SmallDesign.LEFT, SmallDesign.MIDDLE)
    private val right = Point(SmallDesign.RIGHT, SmallDesign.MIDDLE)
    private val empty = Point(SmallDesign.LEFT + 5_000_000, SmallDesign.MIDDLE - 5_000_000)
    private val places get() = checkNotNull(document.openBoard).view.board.all<Footprint>().map { it.at }.toSet()

    @Test
    fun aPressChoosesTheWholeFootprintAndOneOnNothingLetsGo() {
        choice.press(left, REACH)
        assertEquals(1, choice.items.size)
        choice.press(right, REACH, adds = true)
        assertEquals(2, choice.items.size)
        choice.press(left, REACH, adds = true)
        assertEquals(1, choice.items.size)
        choice.press(empty, REACH)
        assertTrue(choice.items.isEmpty())
    }

    @Test
    fun aFrameToTheRightTakesWhatIsInsideAndOneToTheLeftWhatItTouches() {
        val across = Point(SmallDesign.LEFT, SmallDesign.MIDDLE + 5_000_000)
        choice.lift(Point(1_000_000, empty.y), REACH)
        choice.carry(across)
        choice.letGo()
        assertTrue(choice.items.isEmpty())
        choice.lift(across, REACH)
        choice.carry(Point(1_000_000, empty.y))
        choice.letGo()
        assertEquals(1, choice.items.size)
    }

    @Test
    fun whatIsCarriedMovesInOneStep() {
        val way = Point(0, 3_000_000)
        choice.lift(left, REACH)
        choice.carry(left + way)
        assertEquals(way, choice.carried)
        choice.letGo()
        assertTrue(left + way in places)
        document.undo.undo()
        assertTrue(
            document.project.let {
                OpenBoard.of(it, checkNotNull(document.board))
            }.view.board.all<Footprint>().any { it.at == left },
        )
    }

    @Test
    fun whatIsPutBackStays() {
        choice.lift(left, REACH)
        choice.carry(right)
        assertTrue(choice.putBack())
        assertFalse(choice.putBack())
        assertTrue(left in places)
    }

    @Test
    fun whatIsDeletedIsNotChosen() {
        choice.press(left, REACH)
        choice.delete()
        assertFalse(left in places)
        assertTrue(choice.items.isEmpty())
    }

    private companion object {
        const val REACH = 100_000
    }
}
