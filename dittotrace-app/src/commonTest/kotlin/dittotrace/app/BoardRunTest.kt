package dittotrace.app

import dittotrace.board.checks.BoardReport
import dittotrace.board.checks.BoardSurroundings
import dittotrace.board.files.writeBoard
import dittotrace.board.zones.ZoneFiller
import dittotrace.work.Progress
import dittotrace.work.StopSign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoardRunTest {
    private val open = Sample.entries.first().open(null).project.let { OpenBoard.of(it, it.head.boards.first()) }

    private fun text(board: OpenBoard) = writeBoard(board.view.board).decodeToString().lines()

    @Test
    fun aBoardFilledBesideThePageIsAsIfFilledHere() {
        val there = BoardWire.readOrder(open.board.file, BoardWire.order(open))
        val copper = BoardWire.copper(ZoneFiller(there.rules).fill().board)
        val here = open.filledAs(ZoneFiller(open.rules).fill().board)
        val known = BoardWire.readCopper(open, copper)
        // What differs is told by the first line that does.
        assertEquals(null, text(here).zip(text(known)).firstOrNull { (a, b) -> a != b })
    }

    @Test
    fun aBoardCheckedBesideThePageHasTheSameFaults() {
        val open = SmallDesign.document(SmallDesign.pair()).project.let { OpenBoard.of(it, it.head.boards.first()) }
        fun check(board: OpenBoard) = checkHere(board, BoardSurroundings(), null, StopSign.NEVER, Progress.NONE)
        val there = check(BoardWire.readOrder(open.board.file, BoardWire.order(open)))
        val known = BoardReport.read(open.rules, there.toText())
        val here = check(open).violations
        assertTrue(here.isNotEmpty())
        assertEquals(here.map { it.copy(rule = null) }.toSet(), known.violations.map { it.copy(rule = null) }.toSet())
    }
}
