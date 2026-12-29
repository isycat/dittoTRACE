package dittotrace.app

import dittotrace.board.Footprint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SwapJobTest {
    private val document = SmallDesign.document(SmallDesign.board(CROSSED)).also {
        it.take(OpenBoard.of(it.project, it.board!!), it.project)
    }

    @Test
    fun gatesWhoseLinesCrossAreFoundAndSwapped() {
        val job = opened()
        assertEquals(listOf("U1"), job.parts.map { it.second.reference })
        assertTrue(job.isOfGates)
        val swap = assertNotNull(job.chosen)
        assertEquals("A and B", swap.words)
        assertEquals(1, swap.fewer)
        assertEquals(setOf("A", "B"), job.labels().mapTo(HashSet()) { it.second })
        job.apply()
        assertNull(document.tools.job)
        assertEquals(listOf("/B", "/A"), netsOf("U1"))
        document.undo.undo()
        assertEquals(1, document.project.head.boards.size)
    }

    @Test
    fun aBoardWithNothingToSwapSaysSo() {
        document.take(OpenBoard.of(SmallDesign.document().project, SmallDesign.document().board!!), document.project)
        val job = opened()
        assertEquals(emptyList(), job.swaps)
        assertNull(job.part)
    }

    private fun opened(): SwapJob {
        document.tools.jobs.swap()
        val job = document.tools.job as SwapJob
        runTest {
            val work = async { job.work() }
            withContext(Dispatchers.Default) { repeat(TRIES) { if (job.swaps == null) delay(PAUSE) } }
            work.cancel()
        }
        return job
    }

    private fun netsOf(name: String): List<String> {
        val board = document.openBoard!!.view.board
        val part = board.items.items.filterIsInstance<Footprint>().first { it.reference == name }
        return part.pads.map { board.nets.name(it.net) }
    }

    private companion object {
        const val TRIES = 100
        const val PAUSE = 20L
        const val UNITS = """(units (unit (name "A") (pins "1")) (unit (name "B") (pins "2")))"""
        const val ID = "11111111-1111-4111-8111-1111111111"

        private fun pad(number: Int, y: Int, net: String, of: Int) = """(pad "$number" smd rect (at 0 $y) (size 0.4 0.4)
            (layers "F.Cu") (net $net) (pintype "bidirectional") (uuid "$ID$of$number"))"""

        private fun part(name: String, of: Int, more: String, nets: Pair<String, String>) = """(footprint "$name" (layer "F.Cu")
            (uuid "$ID${of}0") (at ${20 * of - 10} 10) (property "Reference" "$name" (at 0 0) (layer "F.Cu") (uuid "$ID${of}9")) $more
            ${pad(1, 0, nets.first, of)} ${pad(2, 2, nets.second, of)})"""

        /** A part with two gates of one pin each, whose lines to the other part cross. */
        val CROSSED = """(kicad_pcb (version 20250901) (generator "pcbnew") (general (thickness 1.6)) (paper "A4")
            (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (25 "Edge.Cuts" user)) (setup (pad_to_mask_clearance 0))
            (net 0 "") (net 1 "/A") (net 2 "/B")
            ${part("U1", 1, UNITS, "1 \"/A\"" to "2 \"/B\"")}
            ${part("J1", 2, "", "2 \"/B\"" to "1 \"/A\"")}
            (gr_rect (start 0 0) (end 40 20) (stroke (width 0.1) (type default)) (fill none) (layer "Edge.Cuts") (uuid "${ID}99"))
        )"""
    }
}
