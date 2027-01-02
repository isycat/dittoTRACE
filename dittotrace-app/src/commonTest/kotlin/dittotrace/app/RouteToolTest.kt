package dittotrace.app

import dittotrace.board.Track
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.routing.RouteMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RouteToolTest {
    private val document = SmallDesign.document()
    private val open = OpenBoard.of(document.project, checkNotNull(document.board)).also { document.take(it, document.project) }
    private val tool = RouteTool(open.rules)

    private val left = Point(SmallDesign.LEFT, SmallDesign.MIDDLE)
    private val right = Point(SmallDesign.RIGHT, SmallDesign.MIDDLE)
    private val above = Point((SmallDesign.LEFT + SmallDesign.RIGHT) / 2, SmallDesign.MIDDLE - 4_000_000)

    private fun press(at: Point) = tool.press(at, REACH, Layer.FRONT_COPPER)

    @Test
    fun aTrackFromPadToPadEndsThere() {
        assertNull(press(left))
        assertNotNull(tool.sketch)
        assertNull(press(above))
        val made = assertNotNull(press(right))
        assertNull(tool.sketch)
        val tracks = made.facts.board.all<Track>().toList()
        assertTrue(tracks.size > 1)
        assertTrue(tracks.any { left in listOf(it.start, it.end) } && tracks.any { right in listOf(it.start, it.end) })
    }

    @Test
    fun aDroppedTrackLeavesNothing() {
        press(left)
        press(above)
        assertTrue(tool.drop())
        assertNull(tool.sketch)
        assertTrue(tool.rules.facts.board.all<Track>().none())
        assertTrue(!tool.drop())
    }

    @Test
    fun aFinishedTrackKeepsWhatWasFixed() {
        press(left)
        assertNull(tool.finish())
        press(left)
        press(above)
        assertTrue(assertNotNull(tool.finish()).facts.board.all<Track>().any())
    }

    @Test
    fun aPairIsRoutedSideBySide() {
        val document = SmallDesign.document(SmallDesign.pair())
        val pair = OpenBoard.of(document.project, checkNotNull(document.board))
        val both = RouteTool(pair.rules, RouteWay.PAIR)
        both.press(left, REACH, Layer.FRONT_COPPER)
        assertNull(both.refusal)
        assertNotNull(both.sketch)
        both.move(right, REACH)
        val made = assertNotNull(both.press(right, REACH, Layer.FRONT_COPPER) ?: both.finish())
        val nets = made.facts.board.all<Track>().groupBy { it.net }
        assertTrue(nets.size == 2 && nets.values.all { tracks -> tracks.any { it.end.x - it.start.x != 0 } })
    }

    @Test
    fun chosenNetsAreRoutedTogether() {
        val nets = open.view.board.nets.run { setOfNotNull(find("/A"), find("/B")) }
        val several = RouteTool(open.rules, RouteWay.SEVERAL, chosenNets = nets)
        several.press(left, REACH, Layer.FRONT_COPPER)
        assertNull(several.refusal)
        assertEquals(2, assertNotNull(several.sketch).count)
    }

    @Test
    fun severalTracksTakeTheirNetsFromThePadsThatArePressed() {
        val several = RouteTool(open.rules, RouteWay.SEVERAL)
        val net = assertNotNull(several.netToAdd(left, REACH, Layer.FRONT_COPPER))
        several.chosenNets = setOf(net)
        // A second press on it begins, which one net alone can't.
        assertNull(several.netToAdd(left, REACH, Layer.FRONT_COPPER))
        several.press(left, REACH, Layer.FRONT_COPPER)
        assertNotNull(several.refusal)
    }

    @Test
    fun tracksThatAreRoutedTogetherAreSetApart() {
        val nets = open.view.board.nets.run { setOfNotNull(find("/A"), find("/B")) }
        val several = RouteTool(open.rules, RouteWay.SEVERAL, chosenNets = nets)
        several.press(left, REACH, Layer.FRONT_COPPER)
        fun rows(): List<Int> {
            several.move(Point(SmallDesign.RIGHT, SmallDesign.MIDDLE - 5_000_000), REACH)
            return assertNotNull(several.sketch).pieces.flatMap { it.points }.map { it.y }
        }
        val close = rows()
        several.change(Together(gap = 2_000_000))
        val apart = rows()
        assertTrue(apart != close, "$close is not $apart")
    }

    @Test
    fun aTrackThatGoesRoundStopsAtTheNearestFreePlace() {
        press(left)
        val on = Point((SmallDesign.LEFT + SmallDesign.RIGHT) / 2, SmallDesign.MIDDLE)
        tool.move(on, REACH)
        assertEquals(on, assertNotNull(tool.sketch).wanted)
        tool.change(tool.settings.copy(mode = RouteMode.MARK_OBSTACLES, keepsViolations = true))
        assertNull(assertNotNull(tool.sketch).wanted)
    }

    @Test
    fun theLengthGrowsWithTheTrack() {
        press(left)
        tool.move(above, REACH)
        val near = assertNotNull(tool.sketch).length
        press(above)
        tool.move(right, REACH)
        assertTrue(assertNotNull(tool.sketch).length > near)
    }

    @Test
    fun aPointerThatRestsMakesNoNewSketch() {
        press(left)
        tool.move(above, REACH)
        val sketch = assertNotNull(tool.sketch)
        tool.move(above, REACH)
        assertSame(sketch, tool.sketch)
        tool.putVia()
        val withVia = tool.sketch
        tool.move(above, REACH)
        assertNotSame(withVia, tool.sketch)
    }

    @Test
    fun anotherLayerTakesAVia() {
        press(left)
        tool.move(above, REACH)
        tool.goOnOn(Layer.BACK_COPPER)
        assertEquals(Layer.BACK_COPPER, tool.layer)
        assertEquals(Layer.FRONT_COPPER, tool.sketch?.layer)
        fun vias() = tool.sketch?.pieces.orEmpty().count { it.layer == null }
        assertEquals(1, vias())
        // Back on its own layer it needs none.
        tool.goOnOn(Layer.FRONT_COPPER)
        assertEquals(0, vias())
        tool.goOnOn(Layer.BACK_COPPER)
        press(above)
        assertEquals(Layer.BACK_COPPER, tool.sketch?.layer)
        tool.move(right, REACH)
        assertEquals(1, vias())
        assertTrue(assertNotNull(tool.sketch).pieces.any { it.layer == Layer.BACK_COPPER })
        // From the via itself it can go on anywhere.
        tool.goOnOn(Layer.FRONT_COPPER)
        assertEquals(Layer.FRONT_COPPER, tool.sketch?.layer)
        assertEquals(1, vias())
    }

    @Test
    fun whatIsLeftIsTheWayToTheOtherPad() {
        press(left)
        val far = assertNotNull(assertNotNull(tool.sketch).left)
        press(above)
        tool.move(right, REACH)
        assertTrue(assertNotNull(assertNotNull(tool.sketch).left) < far)
    }

    @Test
    fun aChosenWidthIsRouted() {
        press(left)
        tool.choose(tool.choices.copy(trackWidth = 300_000, followsTrack = false))
        assertEquals(300_000, tool.sizes.trackWidth)
        press(above)
        assertTrue(assertNotNull(press(right)).facts.board.all<Track>().all { it.width == 300_000 })
    }

    @Test
    fun aRoutedNetIsNoLongerToRouteUntilItIsUndone() {
        fun rows() = netRows(assertNotNull(document.openBoard).nets.nets, toRoute = true, search = "").map { it.name to it.detail }
        assertEquals(listOf("A" to "1 line"), rows())
        press(left)
        press(above)
        document.change("Route a track", open.with(assertNotNull(press(right))))
        assertEquals(emptyList(), rows())
        assertTrue(document.dirty)
        document.undo.undo()
        assertTrue(!document.dirty)
        document.take(OpenBoard.of(document.project, checkNotNull(document.board)), document.project)
        assertEquals(listOf("A" to "1 line"), rows())
    }

    private companion object {
        const val REACH = 200_000
    }
}
