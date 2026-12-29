package dittotrace.app

import dittotrace.board.checks.FootprintLibraries
import dittotrace.board.sync.BoardUpdate
import dittotrace.board.sync.ChangeId
import dittotrace.netlist.NetlistSource
import dittotrace.project.updated
import dittotrace.schematic.connectivity.Connectivity

/**
 * Keeps the nets of a board called as its schematic calls them, where the same is done to both. A net without a name of its own is called
 * after one of its pins, so that a swap of two gates gives new names to nets that lead where they did. What the board [before] waited
 * for already is left as it is.
 */
internal class SameNetNames(private val before: OpenBoard, private val libraries: FootprintLibraries) {
    fun on(after: OpenBoard): OpenBoard {
        val waiting = HashSet<ChangeId>()
        before.updated { change ->
            waiting += change
            false
        }
        val named = after.updated { it.kind == ChangeId.Kind.NET && it !in waiting } ?: return after
        return after.with(after.rules.after(named.board))
    }

    private fun OpenBoard.updated(chosen: (ChangeId) -> Boolean): BoardUpdate? {
        val schematic = project.loadSchematic() ?: return null
        val source = NetlistSource(schematic, Connectivity(ComputerClock).update(schematic), ComputerClock)
        return project.updated(source, libraries, InStep.MATCH, listOf(board)) { _, change -> chosen(change) }.values.singleOrNull()
    }
}
