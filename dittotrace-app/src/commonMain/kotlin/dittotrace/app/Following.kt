package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.board.checks.FootprintLibraries
import dittotrace.board.sync.Answer
import dittotrace.board.sync.BoardUpdate
import dittotrace.board.sync.ChangeEffect
import dittotrace.board.sync.ChangeId
import dittotrace.board.sync.ChangeId.Kind
import dittotrace.board.sync.QuestionId
import dittotrace.board.sync.SchematicUpdateOptions
import dittotrace.board.sync.SingleChange
import dittotrace.board.sync.changes
import dittotrace.board.sync.updatedFrom
import dittotrace.netlist.NetlistSource
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.scopeOf
import dittotrace.project.updated
import dittotrace.project.withMatched
import dittotrace.project.withSchematic
import dittotrace.project.withUpdates

/** What a person says about one board: the [answers] to questions, and the changes that are to be [made] because of them. */
internal class Said(val answers: Map<QuestionId, Answer> = emptyMap(), val made: Set<ChangeId> = emptySet())

/**
 * Has boards of a [project] follow its schematic, of which [source] is known, with footprints from [libraries]. What was said before and
 * still counts is [settled], by the files of the boards.
 */
internal class Follower(
    val project: Project,
    private val source: NetlistSource,
    private val libraries: FootprintLibraries,
    private val settled: Map<String, Map<QuestionId, Answer>> = emptyMap(),
) {
    /**
     * The project with all done to the boards that needs no question, and what was [said] of them. New parts wait to be placed, but for
     * those that were asked for: they come under the board.
     */
    fun followed(said: Map<ProjectBoard, Said>): Project {
        val answers = said.mapValues { (board, said) -> settled[board.file].orEmpty() + said.answers }
        // What the answers bring with them is only known once they are given.
        val all = project.updated(source, libraries, InStep.ASK, said.keys.toList(), answers)
        val made = all.mapValues { (board, update) -> update.unasked(partsOf(board)) + said.getValue(board).made }
        val updates = project.updated(source, libraries, InStep.ASK, said.keys.toList(), answers) { board, id ->
            id in made.getValue(board)
        }
        return project.withUpdates(updates.mapValues { (board, update) -> update.placed(board) })
    }

    /** The same for [later], another state of the project. */
    fun on(later: Project): Follower = Follower(later, sourceOf(checkNotNull(later.loadSchematic())), libraries, settled)

    private fun partsOf(board: ProjectBoard): Set<String> = project.readBoard(board).all<Footprint>().mapTo(HashSet()) { "${it.id}" }

    private fun BoardUpdate.placed(on: ProjectBoard): BoardUpdate {
        val new = added.mapNotNull(board.handles::get).filter { handle ->
            val origin = (board.items[handle] as Footprint).origin.path
            notes.changes().any { it.id.kind == Kind.ADD_PART && it.id.of == "$origin" }
        }
        if (new.isEmpty()) return this
        val view = OpenBoard.of(project, on).rules.after(board).facts.view
        return BoardUpdate(board.under(new) { view.boxOf(it) }, notes, added, open, ofBoard, leavesOut, renamed)
    }

    /** The project whose schematic is in [changes] as [board] has it. */
    fun takenFrom(board: ProjectBoard, changes: Set<ChangeId>): Project {
        val options = SchematicUpdateOptions(updatesFields = true, updatesNets = true, scope = project.scopeOf(board))
        val schematic = source.updatedFrom(project.readBoard(board), options) { it in changes }.schematic
        return project.withSchematic(schematic).withMatched(sourceOf(schematic), listOf(board))
    }
}

/** What this can change on a board with the footprints [parts] without asking. What only simulations need is no reason to change one. */
internal fun BoardUpdate.unasked(parts: Set<String>): Set<ChangeId> {
    val held = open.flatMapTo(HashSet()) { it.holds }
    val safe = notes.changes().filter { it.id !in held && it.isSafe(parts) }
    return if (safe.all { it.isSilent }) emptySet() else safe.mapTo(HashSet()) { it.id }
}

private fun SingleChange.isSafe(parts: Set<String>): Boolean = when (id.kind) {
    // A new part waits until somebody places it.
    Kind.ADD_PART, Kind.REMOVE_PART -> false
    // Where another footprint doesn't suit the tracks it is asked about, and held by that.
    Kind.FOOTPRINT -> effect != ChangeEffect.NO_AUTHOR
    // Tracks go along with a pin. Nets that become one wait for a person.
    Kind.NET -> effect == ChangeEffect.FLOWS || (effect == ChangeEffect.MOVES_COPPER && id.of in parts)
    else -> effect == ChangeEffect.FLOWS
}
