package dittotrace.app

import androidx.compose.runtime.snapshots.Snapshot
import dittotrace.board.checks.Violation
import dittotrace.board.lengths.EqualNet
import dittotrace.board.rules.BoardCheck
import dittotrace.geometry.Point
import dittotrace.model.Severity
import dittotrace.nets.EqualLengths
import dittotrace.nets.NetClass
import dittotrace.nets.NetClasses
import dittotrace.nets.NetPattern
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Four nets of the group QSPI: 14.2, 12.4, 13.9 mm, and one that is not routed. */
class EqualLengthsTest {
    private val document = SmallDesign.document(SmallDesign.board(BOARD)).also { read(it) }
    private val tools = document.tools
    private val open get() = checkNotNull(document.openBoard)

    private fun read(document: DesignDocument) =
        document.take(OpenBoard.of(document.project, checkNotNull(document.board)), document.project)

    private fun net(name: String) = checkNotNull(open.view.board.nets.find("/$name"))

    private suspend fun group(equal: EqualLengths = EQUAL) {
        val group = NetClass("QSPI", priority = 0, equalLengths = equal)
        RulesEdits(document).change("Group", NetClasses(classes = mapOf("QSPI" to group), patterns = listOf(NetPattern("/Q*", "QSPI"))))
        read(document)
        document.equal.read(open)
    }

    @Test
    fun theNetsListSaysHowEqualAGroupIs() = runTest {
        group()
        val nets = open.nets.nets
        val groups = NetGroups.of(RulesEdits(document).classes, nets.map { it.name }).filter { !it.group.isDefault }
        fun rows(equal: Boolean) = netRows(
            nets,
            toRoute = false,
            "",
            setOf(NetRow.OfRules("QSPI")),
            groups.map { NetGroup(it.group, it.sizes, it.nets, document.equal.of(it.group.name).takeIf { equal }) },
        ).map { Triple(it.name, it.detail, it.trail != null) }
        // What is a warning is written in its own colour.
        val quiet = listOf(Triple("QSPI", "", true), Triple("Q0", "14.2 mm", false), Triple("Q1", "", true))
        assertEquals(quiet + listOf(Triple("Q2", "13.9 mm", false), Triple("Q3", "unrouted", false)), rows(true).take(5))
        assertEquals(listOf("4 nets", "14.2 mm", "12.4 mm", "13.9 mm", "to route"), rows(false).take(5).map { it.second })
    }

    @Test
    fun aGroupIsShownWhileItsNetsAreChosen() = runTest {
        group()
        assertNull(document.equal.shown)
        tools.choice.nets = setOf(net("Q0"), net("Q1"))
        assertEquals("QSPI", document.equal.shown?.name)
        assertEquals(listOf(LENGTHS), equalPanels(document).map { it.key })
        assertEquals("2 of 4 equal", document.equal.of("QSPI")?.countInWords)
        tools.choice.nets = setOf(net("Q0"), net("X"))
        assertNull(document.equal.shown)
        group(EqualLengths.NONE)
        tools.choice.nets = setOf(net("Q0"))
        assertNull(document.equal.shown)
    }

    @Test
    fun matchingFollowsTheRuleOfTheGroup() = runTest {
        group()
        tools.choice.nets = setOf(net("Q1"))
        tools.jobs.matchLengths()
        val job = assertIs<EqualJob>(tools.job)
        val work = async { job.work() }
        withContext(Background) { repeat(300) { if (job.after == null) delay(20) } }
        yield()
        work.cancel()
        assertEquals(listOf("Q1", "3 of 4 equal"), job.status)
        assertEquals(listOf("+1.3 mm"), job.labels().map { it.second })
        assertEquals(emptyList(), job.short)
        // Only the net that gets waves is lit, and in the middle over them is how much that adds.
        assertEquals(setOf(net("Q1")), job.lit)
        assertEquals(setOf(net("Q1")), job.frames.keys)
        assertEquals(job.frames.values.single().top, job.labels().single().first)
        job.apply()
        assertNull(tools.job)
        document.equal.read(open)
        assertTrue(assertNotNull(document.equal.of("QSPI")).areEqual)
    }

    @Test
    fun theFrameAroundWavesIsPulledByItsCorners() = runTest {
        group()
        tools.choice.nets = setOf(net("Q1"))
        tools.jobs.matchLengths()
        val job = assertIs<EqualJob>(tools.job)
        val work = async { job.work() }
        suspend fun until(isDone: () -> Boolean) {
            Snapshot.sendApplyNotifications()
            withContext(Background) { repeat(300) { if (!isDone()) delay(20) } }
            yield()
            assertTrue(isDone())
        }
        until { job.frames.isNotEmpty() }
        val first = job.frames.values.single().corners()[WaveCorner.END_RIGHT.ordinal]
        assertNotNull(job.pullAt(first, ROOM)).carry(first + Point(2 * MM, 0))
        until { job.frames.values.single().corners()[WaveCorner.END_RIGHT.ordinal].x > first.x + MM }
        val frame = job.frames.values.single()
        val (from, height) = frame.corners()[WaveCorner.START_LEFT.ordinal] to job.waves.mostAmplitude
        assertNull(job.pullAt(from + Point(MM, MM), ROOM))
        // Along the track the waves begin later, and stay as high as they may be.
        assertNotNull(job.pullAt(from, ROOM)).carry(from + Point(MM, 0))
        assertEquals(height, job.waves.mostAmplitude)
        until { job.frames.values.single() != frame }
        val later = job.frames.values.single()
        assertTrue(abs(from.x + MM - later.corners().first().x) <= 2)
        assertEquals("3 of 4 equal", job.status.last())
        // Across it they get another height, which the field shows.
        val corner = later.corners().first()
        assertNotNull(job.pullAt(corner, ROOM)).carry(corner + Point(0, MM / 5))
        assertTrue(job.waves.mostAmplitude < height)
        until { job.frames.values.single().across.start > later.across.start }
        assertEquals("3 of 4 equal", job.status.last())
        // Where there is no room, the frame stays there to be pulled back.
        val lower = job.frames.values.single()
        val end = lower.corners()[WaveCorner.END_RIGHT.ordinal]
        assertNotNull(job.pullAt(end, ROOM)).carry(Point(corner.x, end.y))
        until { job.short.isNotEmpty() }
        assertEquals(setOf(net("Q1")), job.frames.keys)
        work.cancel()
    }

    @Test
    fun netsOfNoSuchGroupAreMatchedAsBefore() = runTest {
        group(EqualLengths.NONE)
        tools.choice.nets = setOf(net("Q0"), net("Q1"))
        tools.jobs.matchLengths()
        assertIs<LengthJob>(tools.job)
        tools.choice.nets = setOf(net("Q0"))
        tools.jobs.matchLengths()
        assertNull(tools.job)
        assertNotNull(tools.choice.refusal)
    }

    @Test
    fun aTrackUnderWayIsToldWhereItWillEnd() = runTest {
        group()
        fun span(left: Double) = document.equal.spanFor(RouteSketch(net("Q3"), LAYER, emptyList(), emptySet(), left), open)
        assertEquals("13.7 to 14.2 mm", span(14e6)?.words)
        assertEquals(listOf("1.0 mm short", null, "0.3 mm long"), listOf(12.7e6, 14e6, 14.5e6).map { span(it)?.miss })
        assertNull(document.equal.spanFor(RouteSketch(net("X"), LAYER, emptyList(), emptySet(), 1e6), open))
    }

    @Test
    fun unequalNetsAreOneProblem() = runTest {
        group()
        val problems = document.problems
        problems.check()
        problems.checkOn(open.filled() ?: open)
        val problem = problems.all.single { it.check == BoardCheck.SKEW }
        assertEquals("Lengths not equal", problem.check.words)
        assertEquals("QSPI, 1.8 mm apart", problem.where(open.view.board))
        assertEquals("1.8 mm apart", problem.label)
        assertEquals(Severity.ERROR, problem.severity)
        problems.choose(problem)
        // Choosing one of its nets leaves its panel there, the whole group doesn't.
        document.chooseNet(net("Q1"))
        assertNull(document.equal.shown)
        tools.choice.nets = open.nets.nets.filter { it.name.startsWith("/Q") }.mapTo(HashSet()) { it.net }
        assertNotNull(document.equal.shown)
    }

    @Test
    fun theChecksHaveARowForEqualLengths() {
        val rows = BOARD_CHECKS.single { it.title == "Tracks and pairs" }.rows
        assertEquals(listOf("Width", "Length", "Equal lengths"), rows.take(3).map { it.name })
        assertEquals(Severity.ERROR, rows[2].level(emptyMap()))
    }

    @Test
    fun amountsAreWrittenAsFineAsTheyAreCompared() {
        assertEquals("1.8 mm" to "0.5 mm", EqualWords(500_000, false).let { it(1.8e6) to it.allowed })
        assertEquals("0.12 mm" to "0.1 mm", EqualWords(100_000, false).let { it(120_000.0) to it.allowed })
        assertEquals("81.3 ps" to "3 ps", EqualWords(3_000_000, true).let { it(81.3e6) to it.allowed })
        assertEquals("", EqualLengths.NONE.summary)
        assertEquals("Equal within 0.5 mm", EQUAL.summary)
        val fault = Violation.Unequal("A;b", 500_000, EqualNet(1, "/A", 3e6), EqualNet(2, "/B", 1e6))
        assertEquals("2.0 mm apart", fault.apartInWords)
    }

    private companion object {
        const val MM = 1_000_000
        const val ROOM = 200_000.0
        val EQUAL = EqualLengths(EqualLengths.Limit(500_000, 3_000_000, isOn = true))
        val LAYER = dittotrace.model.Layer.FRONT_COPPER

        private fun wire(net: String, y: Int, to: Double, isRouted: Boolean = true) = """(footprint "P" (layer "F.Cu") (at 5 $y)
            (pad "1" smd rect (at 0 0) (size 0.4 0.4) (layers "F.Cu") (net "/$net"))
            (pad "2" smd rect (at $to 0) (size 0.4 0.4) (layers "F.Cu") (net "/$net")))""" +
            if (isRouted) """(segment (start 5 $y) (end ${5 + to} $y) (width 0.2) (layer "F.Cu") (net "/$net"))""" else ""

        val BOARD = """(kicad_pcb (version 20250926) (generator "pcbnew") (general (thickness 1.6)) (paper "A4")
            (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (25 "Edge.Cuts" user)) (setup (pad_to_mask_clearance 0))
            ${wire("Q0", 5, 14.2)} ${wire("Q1", 9, 12.4)} ${wire("Q2", 13, 13.9)} ${wire("Q3", 17, 14.0, isRouted = false)}
            ${wire("X", 20, 6.0)}
            (gr_rect (start 0 0) (end 40 25) (stroke (width 0.1) (type default)) (fill none) (layer "Edge.Cuts")))"""
    }
}
