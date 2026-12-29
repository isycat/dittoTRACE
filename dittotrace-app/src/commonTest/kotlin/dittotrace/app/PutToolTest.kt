package dittotrace.app

import com.isycat.compose.ditto.MenuItem
import dittotrace.board.Barcode
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.Dimension
import dittotrace.board.Footprint
import dittotrace.board.GeneratedTable
import dittotrace.board.Track
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.routing.RoutingSettings
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PutToolTest {
    private val document = SmallDesign.document()
    private val open = OpenBoard.of(document.project, checkNotNull(document.board)).also { document.take(it, document.project) }
    private val pad = Point(SmallDesign.LEFT, SmallDesign.MIDDLE)
    private val corners = listOf(Point(2_000_000, 2_000_000), Point(38_000_000, 2_000_000), Point(38_000_000, 18_000_000))

    private fun put(kind: PutKind, points: List<Point> = corners) =
        assertNotNull(NewThings(open, Layer.FRONT_COPPER, null).put(kind, points).board).items

    private fun new(kind: PutKind, points: List<Point> = corners) = buildList {
        put(kind, points).forEach { handle, item -> if (handle !in open.view.board.items) add(item) }
    }

    @Test
    fun aRightPressNeverStopsATool() {
        val tools = document.tools
        val press = Pressing(adds = false, next = false)
        fun menu() = tools.menu(corners.last()).filterIsInstance<MenuItem>()
        tools.take(PutKind.COPPER)
        assertEquals(listOf("Stop"), menu().map { it.text })
        corners.forEach { tools.press(it, press) }
        assertEquals(listOf("Finish", "Stop"), menu().map { it.text })
        menu().first().onClick()
        assertEquals(PutKind.COPPER, tools.put?.kind)
        menu().last().onClick()
        assertNull(tools.put)
        tools.takeRoute()
        assertEquals(listOf("Stop"), menu().map { it.text })
        tools.takeMeasure()
        assertEquals(listOf("Stop"), menu().map { it.text })
    }

    @Test
    fun aViaOnAPadHasItsNet() {
        val via = new(PutKind.VIA, listOf(pad)).single() as Via
        assertEquals(open.view.board.nets.find("/A"), via.net)
    }

    @Test
    fun aViaKeepsOffWhatIsOfAnotherNet() {
        val pad = Point((SmallDesign.LEFT + SmallDesign.RIGHT) / 2, SmallDesign.MIDDLE)
        val wanted = Point(pad.x + 700_000, pad.y)
        val things = NewThings(open, Layer.FRONT_COPPER, open.view.board.nets.find("/A"))
        val board = assertNotNull(things.put(PutKind.VIA, listOf(wanted)).board)
        val via = board.all<Via>().single()
        assertEquals(open.view.board.nets.find("/A"), via.net)
        val halfOfPad = 500_000
        val apart = 190_000
        val gap = maxOf(abs(via.at.x - pad.x), abs(via.at.y - pad.y)) - halfOfPad - via.stack.main.size.x / 2
        assertTrue(gap >= apart, "$gap is less than $apart, at ${via.at}")
        assertTrue(abs(via.at.x - wanted.x) < 1_000_000 && abs(via.at.y - wanted.y) < 1_000_000)
    }

    @Test
    fun aViaPushesTheTracksInItsWay() {
        val tool = RouteTool(open.rules)
        for (x in listOf(SmallDesign.LEFT, SmallDesign.RIGHT)) {
            if (x == SmallDesign.RIGHT) tool.press(Point(x - 10_000_000, 5_000_000), REACH, Layer.FRONT_COPPER)
            tool.press(Point(x, SmallDesign.MIDDLE), REACH, Layer.FRONT_COPPER)
        }
        val routed = open.with(open.rules.after(checkNotNull(tool.rules.facts.board)))
        val at = Point(20_000_000, 5_300_000)
        val things = NewThings(routed, Layer.FRONT_COPPER, routed.view.board.nets.find("/B"), RoutingSettings().withPush(true))
        val board = assertNotNull(things.put(PutKind.VIA, listOf(at)).board)
        assertEquals(at, board.all<Via>().single().at)
        assertTrue(
            board.all<Track>().map {
                it.start to it.end
            }.toSet() != routed.view.board.all<Track>().map { it.start to it.end }.toSet(),
        )
    }

    @Test
    fun aLaserViaNeedsInnerLayers() {
        val put = NewThings(open, Layer.FRONT_COPPER, null).put(PutKind.LASER_VIA, listOf(pad))
        assertNull(put.board)
        assertNotNull(put.refusal)
    }

    @Test
    fun everythingNewIsWhatItIsCalled() {
        assertTrue(new(PutKind.COPPER).single() is Zone)
        assertNotNull((new(PutKind.KEEP_OUT).single() as Zone).rule)
        assertTrue(new(PutKind.TEXT).single() is BoardText)
        assertTrue(new(PutKind.BARCODE).single() is Barcode)
        assertEquals(2, new(PutKind.DRAWING).filterIsInstance<BoardShape>().size)
        assertEquals(corners.first(), (new(PutKind.HOLE).single() as Footprint).at)
    }

    @Test
    fun aTableIsPutWhereItCanBeSeen() {
        assertTrue(new(PutKind.LAYER_TABLE, listOf(pad)).any { it is GeneratedTable })
        assertTrue(Layer.DRAWINGS !in document.sight.showing.hidden)
    }

    @Test
    fun aDimensionStandsOffByWhereThePointerIs() {
        val kind = (new(PutKind.DIMENSION).single() as Dimension).kind as Dimension.Aligned
        assertEquals(16_000_000, kind.height)
    }

    @Test
    fun anAreaEndsWhereItBegan() {
        val tool = PutTool(PutKind.COPPER)
        for (corner in corners) assertNull(tool.press(corner, REACH))
        assertEquals(corners, tool.press(corners.first(), REACH))
        assertTrue(!tool.drop())
    }

    @Test
    fun teardropsAreSwitched() {
        val board = NewThings.withTeardrops(open.view.board, emptySet())
        val pads = board.all<Footprint>().flatMap { it.pads }.toList()
        assertTrue(pads.isNotEmpty() && pads.all { it.teardrops.isOn })
        assertTrue(NewThings.withTeardrops(board, emptySet()).all<Footprint>().flatMap { it.pads }.none { it.teardrops.isOn })
    }

    @Test
    fun aToolStaysInTheHandForTheNextOne() {
        document.tools.take(PutKind.VIA)
        document.tools.press(Point(5_000_000, 5_000_000), Pressing(adds = false, next = false))
        assertEquals(1, assertNotNull(document.openBoard).view.board.all<Via>().count())
        assertEquals(PutKind.VIA, document.tools.put?.kind)
        document.undo.undo()
        document.tools.putAway()
        assertNull(document.tools.put)
    }

    @Test
    fun whatANewTextSaysCanBeChanged() {
        val text = new(PutKind.TEXT).single()
        assertEquals("Text", text.words)
        assertEquals("Rev B", text.saying("Rev B").words)
    }

    private companion object {
        const val REACH = 100_000
    }
}
