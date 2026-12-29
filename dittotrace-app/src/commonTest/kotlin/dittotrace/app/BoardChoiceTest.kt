package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.board.Track
import dittotrace.geometry.Point
import dittotrace.model.Layer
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
    fun whatIsCarriedComesOntoTheGrid() {
        val beside = Point(210_000, 130_000)
        choice.lift(left + beside, REACH)
        choice.carry(left + beside + Point(1_020_000, 2_960_000))
        assertEquals(Point(1_000_000, 3_000_000), choice.carried)
    }

    @Test
    fun tracksFollowWhatIsCarried() {
        val tool = document.tools
        tool.takeRoute()
        listOf(left, Point(SmallDesign.LEFT + 5_000_000, SmallDesign.MIDDLE - 4_000_000), right).forEach {
            checkNotNull(tool.route).press(it, REACH, Layer.FRONT_COPPER)?.let { made ->
                document.change("Route a track", checkNotNull(document.openBoard).with(made))
            }
        }
        tool.putAway()
        assertTrue(checkNotNull(document.openBoard).missing.isEmpty())
        val to = left + Point(0, 3_000_000)
        val besideTheTrack = Point(-350_000, 350_000)
        choice.lift(left + besideTheTrack, REACH)
        choice.carry(to + besideTheTrack)
        assertTrue(choice.tracks.first.any { to in it.points })
        assertTrue(choice.tracks.second.isNotEmpty())
        choice.letGo()
        val open = checkNotNull(document.openBoard)
        assertTrue(open.missing.isEmpty())
        assertTrue(open.view.board.all<Track>().any { to in listOf(it.start, it.end) })
    }

    @Test
    fun aMissingLinkFollowsWhatIsCarried() {
        val open = checkNotNull(document.openBoard)
        val way = Point(0, 3_000_000)
        assertEquals(setOf(left, right), open.missing.single().run { setOf(from, to) })
        choice.lift(left, REACH)
        val ends = open.missing.endsWhile(choice.items, way) { open.rules.facts.connectivity.value }
        assertEquals(setOf(left + way, right), ends.values.single().toSet())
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
        document.tools.edits.delete()
        assertFalse(left in places)
        assertTrue(choice.items.isEmpty())
    }

    private companion object {
        const val REACH = 100_000
    }
}
