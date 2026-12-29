package dittotrace.app

import dittotrace.autorouting.AutoRouteOptions
import dittotrace.board.Footprint
import dittotrace.board.Track
import dittotrace.board.TrackSegment
import dittotrace.board.edited
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoardJobTest {
    private val document = SmallDesign.document().also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }
    private val tools = document.tools
    private val board get() = checkNotNull(document.openBoard).view.board

    /** Works on [job] beside the test until [isDone]. */
    private fun workOn(job: BoardJob, isDone: () -> Boolean) = runTest {
        val work = async { job.work() }
        withContext(Dispatchers.Default) {
            repeat(TRIES) { if (!isDone()) delay(PAUSE) }
        }
        yield()
        work.cancel()
        assertTrue(isDone(), "The work came to an end")
    }

    private fun track(net: String, y: Int, length: Int) = TrackSegment(
        id = Uuid.ofName(net),
        start = Point(SmallDesign.LEFT, y),
        end = Point(SmallDesign.LEFT + length, y),
        width = WIDTH,
        layer = Layer.FRONT_COPPER,
        net = checkNotNull(board.nets.find(net)),
    )

    @Test
    fun allNetsAreTracedAndKeptWhenAsked() {
        tools.jobs.auto()
        val job = tools.job as AutoJob
        assertEquals(listOf("1 net, 1 line left to route"), job.status)
        job.start()
        workOn(job) { job.result != null }
        assertEquals(AutoOutcome.DONE, job.outcome)
        assertTrue(job.traced > 0)
        assertTrue(board.all<Track>().none(), "Nothing is on the board before it is kept")
        job.keep()
        assertNull(tools.job)
        assertTrue(board.all<Track>().any())
    }

    @Test
    fun whatAWorkerIsToldAndTellsArrivesWhole() {
        val open = checkNotNull(document.openBoard)
        val wanted = AutoRouteOptions(nets = setOf(checkNotNull(board.nets.find("/A"))), mostVias = 3)
        val (told, options) = AutoWire.readOrder(AutoWire.order(open, wanted), open.project.toFile())
        assertEquals(3, options.mostVias)
        assertEquals(listOf("/A"), options.nets.orEmpty().map(told.view.board.nets::name))
        val news = ArrayList<AutoNews>()
        val end = traceHere(told, options, { false }) { news += AutoWire.readNews(AutoWire.news(it.newsSince(told.view.board))) }
        assertTrue(news.any { it.copper.pieces.isNotEmpty() }, "The tracks are seen before the end")
        val back = AutoWire.readEnd(AutoWire.end(end), end.after.project.toFile())
        assertTrue(back.result.isComplete)
        assertTrue(back.after.view.board.tracedSince(board) > 0)
    }

    @Test
    fun aRunThatIsUndoneLeavesNothing() {
        tools.jobs.auto()
        val job = tools.job as AutoJob
        job.start()
        workOn(job) { job.result != null }
        job.cancel()
        assertNull(tools.job)
        assertTrue(board.all<Track>().none())
    }

    @Test
    fun aShorterNetGetsWaves() {
        val tracks = listOf(track("/A", FIRST_ROW, LONG), track("/B", SECOND_ROW, LONG - DIFFERENCE))
        tools.choice.keep("Tracks", board.edited { tracks.forEach { add(it) } })
        tools.jobs.matchLengths()
        assertEquals("Choose two or more nets first", tools.choice.refusal)
        tools.choice.nets = tracks.mapTo(HashSet()) { it.net }
        tools.jobs.matchLengths()
        val job = tools.job as LengthJob
        workOn(job) { job.rows.isNotEmpty() }
        assertTrue(job.rows.all { it.matches })
        val row = assertNotNull(job.rows.find { it.name == "B" })
        assertTrue(row.added > DIFFERENCE - job.wishes.within)
        assertEquals(1, job.labels().size)
        job.apply()
        assertNull(tools.job)
        assertTrue(board.all<Track>().toList().size > tracks.size)
    }

    @Test
    fun aPartInTheHandGoesWhereThePressIs() {
        val from = Point((SmallDesign.LEFT + SmallDesign.RIGHT) / 2, SmallDesign.MIDDLE)
        tools.choice.press(from, WIDTH)
        val part = tools.choice.items.single()
        tools.hover(from)
        tools.choice.takeInHand()
        val to = Point(from.x, from.y + DIFFERENCE)
        tools.hover(to)
        tools.press(to, Pressing(adds = false, next = false))
        assertEquals(to, (board.items.find(part) as Footprint).at)
        assertTrue(!tools.choice.isInHand)
    }

    private companion object {
        const val TRIES = 200
        const val PAUSE = 50L
        const val WIDTH = 200_000
        const val FIRST_ROW = 3_000_000
        const val SECOND_ROW = 16_000_000
        const val LONG = 20_000_000
        const val DIFFERENCE = 4_000_000
    }
}
