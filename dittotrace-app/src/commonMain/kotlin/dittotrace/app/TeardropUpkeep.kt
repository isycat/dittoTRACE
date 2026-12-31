package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Zone
import dittotrace.board.rules.BoardFacts
import dittotrace.board.rules.RuleBook
import dittotrace.board.zones.ZoneFiller
import dittotrace.board.zones.teardrops.Teardrops
import dittotrace.geometry.toList
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.boardRules
import dittotrace.project.boardSettings
import dittotrace.project.withBoards
import dittotrace.work.Progress
import dittotrace.work.StopSign

/** This with the teardrops that suit it after an edit of the board [before]. */
internal fun OpenBoard.withTeardropsSince(before: OpenBoard): OpenBoard =
    rules.teardropsSince(before.rules.facts)?.let { with(rules.after(it)) } ?: this

/** This with the teardrops that suit its boards after an edit of the project [before], of which one board can be [open]. */
internal fun Project.withTeardropsSince(before: Project, open: OpenBoard?): Project {
    val updated = head.boards.filter { !it.isLocked }.mapNotNull { board ->
        val old = before.head.board(board.file) ?: return@mapNotNull null
        if (readBoard(board) === before.readBoard(old)) return@mapNotNull null
        val was = (open?.takeIf { it.project === before && it.board.file == board.file } ?: OpenBoard.of(before, old)).rules
        val now = if (hasRulesOf(before, old)) was.after(readBoard(board)) else OpenBoard.of(this, board).rules
        now.teardropsSince(was.facts)?.let { board to it }
    }
    return if (updated.isEmpty()) this else withBoards(updated.toMap(), filled = false)
}

private fun Project.hasRulesOf(before: Project, board: ProjectBoard): Boolean =
    boardSettings(board) == before.boardSettings(board) && boardRules(board) == before.boardRules(board)

/** The board with other teardrops than it has, or null where they are right for what was changed since [before]. */
private fun RuleBook.teardropsSince(before: BoardFacts): Board? {
    val board = facts.board
    if (board === before.board) return null
    val updated = Teardrops(this).updated(before)
    return updated.takeIf { it !== board && it.teardrops() != board.teardrops() }
}

/** What teardrops are, without their handles and the order in which they were made. */
private fun Board.teardrops(): Set<List<Any?>> =
    all<Zone>().filter { it.teardrop != null }.mapTo(HashSet()) { listOf(it.id, it.layers, it.net, it.outline?.outline?.points?.toList()) }

/**
 * The board of [rules] with its areas filled. A file without copper lacks the teardrops too, so where there are none, those that are asked
 * for are made as well.
 */
internal fun poured(rules: RuleBook, stop: StopSign = StopSign.NEVER, progress: Progress = Progress.NONE): Board {
    val teardrops = Teardrops(rules, stop, progress)
    val isWithout = rules.facts.zones.none { it.item.teardrop != null && it.parent == null }
    return (if (isWithout && teardrops.areUsed) teardrops.filled() else ZoneFiller(rules, stop, progress).fill()).board
}
