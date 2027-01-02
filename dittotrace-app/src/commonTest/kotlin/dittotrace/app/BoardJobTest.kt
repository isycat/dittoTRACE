package dittotrace.app

import dittotrace.autorouting.AutoRouteOptions
import dittotrace.board.Footprint
import dittotrace.board.PadShape
import dittotrace.board.PadStack
import dittotrace.board.Track
import dittotrace.board.TrackSegment
import dittotrace.board.Via
import dittotrace.board.edited
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import dittotrace.project.withNewBoard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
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
        val asked = assertNotNull(job.asks)
        assertEquals("A traced", asked.text)
        assertEquals(listOf("Undo", "Trace again", "Keep"), asked.answers.map { it.text })
        assertEquals(listOf(AUTO), job.panels().map { it.key })
        assertTrue(job.traced > 0)
        assertTrue(asked.about.startsWith("0 vias, ") && asked.about.endsWith(" mm, no problems"), asked.about)
        asked.answer(isLikely = true)
        assertNull(tools.job)
        assertTrue(board.all<Track>().any())
    }

    @Test
    fun whatCameOfChosenNetsIsOnlyAskedAbout() {
        tools.choice.nets = setOf(checkNotNull(board.nets.find("/A")))
        tools.jobs.auto()
        val job = tools.job as AutoJob
        assertNull(job.asks)
        job.start()
        workOn(job) { job.result != null }
        assertNotNull(job.asks)
        assertTrue(job.panels().isEmpty(), "Nothing stands beside it")
        assertEquals(tools.edits.nets, job.netsToTrace)
        assertNull(job.stuck)
    }

    @Test
    fun viasCanStayWhereTracksAreTakenOut() {
        val net = checkNotNull(board.nets.find("/A"))
        val via = Via(Uuid.ofName("via"), Point(SmallDesign.MIDDLE, SmallDesign.MIDDLE), PadStack(PadShape()), net = net)
        tools.choice.keep("Tracks", board.edited { listOf(track("/A", SmallDesign.MIDDLE, 2 * WIDTH), via).forEach { add(it) } })
        tools.trackEdits.takeOut(null, keepsVias = true)
        assertTrue(board.all<Track>().none())
        assertEquals(1, board.all<Via>().count())
        tools.trackEdits.takeOut(null)
        assertTrue(board.all<Via>().none())
    }

    @Test
    fun whatAWorkerIsToldAndTellsArrivesWhole() {
        val open = checkNotNull(document.openBoard)
        val wanted = AutoRouteOptions(nets = setOf(checkNotNull(board.nets.find("/A"))), mostVias = 3)
        val (told, options) = AutoWire.readOrder(AutoWire.order(open, wanted), open.project.toFile())
        assertEquals(3, options.mostVias)
        assertEquals(listOf("/A"), options.nets.orEmpty().map(told.view.board.nets::name))
        val news = ArrayList<AutoNews>()
        val reporter = AutoReporter(told)
        val end = traceHere(told, options, { false }) { news += AutoWire.readNews(AutoWire.news(reporter.news(it), told), open) }
        assertTrue(news.any { it.copper.pieces.isNotEmpty() }, "The tracks are seen before the end")
        val net = checkNotNull(board.nets.find("/A"))
        assertEquals(listOf(net), news.first().left.links.map { it.net })
        assertTrue(news.first().left.links.single().let { it.isOn(setOf(it.a)) && it.a in board.items.handles })
        assertTrue(news.last().left.links.isEmpty(), "The line goes once there are tracks")
        assertTrue(news.last().left.netsOf(open).single { it.net == net }.run { isWhole && length.total > 0 })
        val back = AutoWire.readEnd(AutoWire.end(end), end.after.project.toFile())
        assertTrue(back.result.isComplete)
        assertTrue(back.after.view.board.tracedSince(board) > 0)
    }

    /** The work on a job ends with the view and begins again with it, as where another tab is in front for a while. */
    @Test
    fun aFinishedRunIsNotDoneAgainWhenTheViewComesBack() {
        val job = traceAll()
        val (result, traced) = job.result to board
        runTest {
            val work = async { job.work() }
            withContext(Dispatchers.Default) { delay(LONG_ENOUGH) }
            yield()
            work.cancel()
        }
        assertSame(result, job.result)
        assertSame(traced, board)
        document.undo.undo()
        assertNull(document.undo.nextUndo, "There is one step")
        assertTrue(tracks().none())
    }

    @Test
    fun aFinishedRunCanBeAskedForAgain() {
        val job = traceAll()
        val result = job.result
        job.start()
        workOn(job) { job.result != null }
        assertNotSame(result, job.result)
        assertTrue(tracks().any())
    }

    @Test
    fun aRunThatIsUndoneCanBeBroughtBack() {
        traceAll().asks?.answer(isLikely = false)
        assertNull(tools.job)
        assertTrue(tracks().none())
        document.undo.redo()
        assertTrue(tracks().any(), "Redo brings the tracks back")
    }

    @Test
    fun aRunThatIsGivenUpLeavesNothing() {
        tools.jobs.auto()
        (tools.job as AutoJob).run {
            start()
            cancel()
        }
        assertNull(tools.job)
        assertFalse(document.dirty)
        assertNull(document.undo.nextUndo)
    }

    @Test
    fun toGoOnWithOtherWorkKeepsTheTracks() {
        traceAll()
        tools.take(PutKind.VIA)
        assertNull(tools.job)
        assertTrue(tracks().any())
        document.undo.undo()
        assertTrue(tracks().none(), "One step takes them back")
        assertNull(document.undo.nextUndo)
    }

    @Test
    fun anEditKeepsTheTracksAndLookingAnswersNothing() {
        val job = traceAll()
        document.side = DesignDocument.Side.SCHEMATIC
        document.side = DesignDocument.Side.BOARD
        tools.press(Point((SmallDesign.LEFT + SmallDesign.RIGHT) / 2, SmallDesign.MIDDLE), Pressing(adds = false, next = false))
        assertEquals(job, tools.job)
        tools.choice.choose(setOf(board.items.handles.first { board.items[it] is Footprint }))
        tools.edits.turn()
        assertNull(tools.job)
        assertTrue(tracks().any())
        document.undo.undo()
        assertTrue(tracks().any(), "The edit is a step of its own")
        document.undo.undo()
        assertTrue(tracks().none())
    }

    @Test
    fun aStepBackWhileItIsAskedTakesTheTracksAway() {
        traceAll()
        document.undo.undo()
        assertNull(tools.job)
        assertTrue(tracks().none())
    }

    @Test
    fun oneStepTakesTheTracksOutOfABoardThatIsNoLongerShown() {
        document.change("Add a board", document.project.withNewBoard("Second"))
        val (first, second) = document.project.head.boards
        document.take(OpenBoard.of(document.project, first), document.project)
        traceAll()
        document.show(second)
        assertNull(tools.job)
        fun tracks() = OpenBoard.of(document.project, checkNotNull(document.project.head.board(first.file))).view.board.all<Track>()
        assertTrue(tracks().any(), "Another board keeps the tracks")
        document.undo.undo()
        assertTrue(tracks().none())
        assertEquals(second.file, document.board?.file)
        document.undo.redo()
        assertTrue(tracks().any())
    }

    @Test
    fun problemsFromBeforeAreToldApart() {
        // So near to the edge of the board is wrong with any rules.
        tools.choice.keep("Track", board.edited { add(track("/B", 2 * SmallDesign.MIDDLE, SHORT).copy(net = 0)) })
        val asked = assertNotNull(traceAll().asks)
        assertTrue("\n" in asked.about && asked.about.endsWith("there before"), asked.about)
    }

    @Test
    fun toTraceAgainBeginsWithoutTheTracks() {
        val job = traceAll()
        job.start()
        assertTrue(tracks().none())
        workOn(job) { job.result != null }
        job.keep()
        document.undo.undo()
        assertNull(document.undo.nextUndo, "It is one step however often it ran")
    }

    /** The tracks of the design as it would be saved. */
    private fun tracks() = OpenBoard.of(document.project, checkNotNull(document.board)).view.board.all<Track>()

    private fun traceAll(): AutoJob {
        tools.jobs.auto()
        val job = tools.job as AutoJob
        job.start()
        workOn(job) { job.result != null }
        return job
    }

    @Test
    fun aShorterNetGetsWaves() {
        val tracks = listOf(track("/A", FIRST_ROW, LONG), track("/B", SECOND_ROW, LONG - DIFFERENCE))
        tools.choice.keep("Tracks", board.edited { tracks.forEach { add(it) } })
        tools.jobs.matchLengths()
        assertEquals("Select two or more nets first", tools.choice.refusal)
        tools.choice.nets = tracks.mapTo(HashSet()) { it.net }
        tools.jobs.matchLengths()
        val job = tools.job as LengthJob
        workOn(job) { job.rows.isNotEmpty() }
        assertTrue(job.rows.all { it.matches })
        val row = assertNotNull(job.rows.find { it.name == "B" })
        assertTrue(row.added > DIFFERENCE - job.wishes.within)
        assertEquals(1, job.labels().size)
        assertEquals(setOf(tracks[1].net), job.frames.keys)
        job.apply()
        assertNull(tools.job)
        assertTrue(board.all<Track>().toList().size > tracks.size)
    }

    @Test
    fun tracksMakeWayForTheOneInTheMiddle() {
        val row = SmallDesign.MIDDLE + DIFFERENCE
        val tracks = listOf(track("/A", row, LONG), track("/B", row + 2 * WIDTH, LONG))
        tools.choice.keep("Tracks", board.edited { tracks.forEach { add(it) } })
        tools.jobs.spread()
        assertEquals(BoardJobs.TWO_TRACKS, tools.choice.refusal)
        val items = HashSet<Int>()
        board.items.forEach { handle, item -> if (item is Track) items += handle }
        tools.choice.choose(items)
        tools.jobs.spread()
        val job = tools.job as SpreadJob
        job.apart = LITTLE
        workOn(job) { job.isApart }
        assertNull(job.shown, "Tracks that are so far apart already stay")
        job.apart = FAR
        workOn(job) { job.hasNoRoom }
        assertNull(job.shown)
        job.apart = WANTED
        workOn(job) { job.shown != null }
        assertTrue(!job.isApart && !job.hasNoRoom)
        job.apply()
        assertNull(tools.job)
        val rows = board.all<TrackSegment>().groupBy({ it.net }) { it.start.y }.values.map { ys -> ys.max() }
        assertTrue(board.all<TrackSegment>().any { it.start.y == it.end.y && it.start.y >= rows.min() + job.apart + WIDTH - ROUNDING })
    }

    @Test
    fun shortTracksGoFarApart() {
        val row = SmallDesign.MIDDLE + DIFFERENCE
        val rows = listOf("/A", "/B").mapIndexed { i, net -> track(net, row + i * 2 * WIDTH, SHORT) }
        tools.choice.keep("Tracks", board.edited { rows.forEach { add(it) } })
        val items = HashSet<Int>()
        board.items.forEach { handle, item -> if (item is Track) items += handle }
        tools.choice.choose(items)
        tools.jobs.spread()
        val job = tools.job as SpreadJob
        job.apart = DIFFERENCE
        workOn(job) { job.shown != null || job.hasNoRoom }
        assertNotNull(job.shown, "Tracks of 10 mm go 4 mm apart")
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

        /** More than a run on the small board takes, in milliseconds. */
        const val LONG_ENOUGH = 2_000L
        const val LITTLE = 10_000
        const val WANTED = 500_000
        const val FAR = 100_000_000
        const val WIDTH = 200_000
        const val ROUNDING = 20
        const val FIRST_ROW = 3_000_000
        const val SECOND_ROW = 16_000_000
        const val SHORT = 10_000_000
        const val LONG = 20_000_000
        const val DIFFERENCE = 4_000_000
    }
}
