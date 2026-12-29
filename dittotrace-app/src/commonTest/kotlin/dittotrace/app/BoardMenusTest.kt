package dittotrace.app

import com.isycat.compose.ditto.MenuItem
import dittotrace.board.Footprint
import dittotrace.board.editing.Edge
import dittotrace.geometry.Point
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BoardMenusTest {
    private val document = SmallDesign.document()
    private val tools = document.tools
    private val left = Point(SmallDesign.LEFT, SmallDesign.MIDDLE)
    private val right = Point(SmallDesign.RIGHT, SmallDesign.MIDDLE)
    private val parts: List<Footprint>
        get() = checkNotNull(document.openBoard).view.board.run { items.handles.asList().mapNotNull { items[it] as? Footprint } }

    @BeforeTest
    fun open() = document.take(OpenBoard.of(document.project, checkNotNull(document.board)), document.project)

    @Test
    fun aRightPressOffersWhatAPartCanDo() {
        assertTrue(tools.choice.pointAt(left, REACH))
        val names = tools.menus.onChosen().filterIsInstance<MenuItem>().map { it.text }
        assertEquals(
            listOf("Move", "Turn", "Turn to the back", "Auto trace its nets", "Fan out its pins", "Choose all like this") +
                listOf("Update from the library", "Compare with the library", "Lock", "Delete"),
            names,
        )
        assertFalse(tools.choice.pointAt(Point(5_000_000, 3_000_000), REACH))
    }

    @Test
    fun turningTwiceAndBackLeavesThePlace() {
        tools.choice.press(left, REACH)
        tools.edits.turn()
        assertEquals(90.0, tools.edits.part?.transform?.rotation?.degrees)
        tools.edits.flip()
        assertTrue(tools.edits.isOnBack)
        assertEquals(left, tools.edits.part?.at)
    }

    @Test
    fun aLockedPartStays() {
        tools.choice.press(left, REACH)
        tools.edits.lock(true)
        assertTrue(tools.edits.isLocked)
        tools.edits.place(left + Point(0, 2_000_000))
        assertEquals(left, tools.edits.part?.at)
    }

    @Test
    fun aTypedPlaceMovesThePart() {
        tools.choice.press(left, REACH)
        tools.edits.place(left + Point(0, 2_000_000))
        assertEquals(left + Point(0, 2_000_000), tools.edits.part?.at)
    }

    @Test
    fun partsLineUp() {
        tools.choice.press(left, REACH)
        tools.edits.place(left + Point(0, 2_000_000))
        tools.choice.press(right, REACH, adds = true)
        tools.edits.lineUp(Edge.TOP)
        assertEquals(1, parts.filter { it.at.x != 20_000_000 }.map { it.at.y }.distinct().size)
    }

    @Test
    fun aMeasureKeepsItsEnds() {
        val tool = MeasureTool()
        tool.press(left)
        tool.move(right)
        assertEquals(20_000_000.0, tool.length)
        tool.press(right)
        tool.move(left)
        assertEquals(20_000_000.0, tool.length)
    }

    private companion object {
        const val REACH = 100_000
    }

    @Test
    fun theGapBetweenTwoPadsIsToldWithWhatDecidesIt() {
        val document = SmallDesign.document()
        val open = OpenBoard.of(document.project, checkNotNull(document.board))
        val parts = open.view.board.items.run { buildList { forEach { handle, item -> if (item is Footprint) add(handle to item.at.x) } } }
        val (left, middle) = parts.sortedBy { it.second }.map { it.first }
        val gap = checkNotNull(Gap.between(open, left, middle))
        assertEquals(9_000_000, gap.now)
        assertTrue(checkNotNull(gap.needed) > 0)
        assertEquals("Net group Default", gap.voices.first().name)
    }
}
