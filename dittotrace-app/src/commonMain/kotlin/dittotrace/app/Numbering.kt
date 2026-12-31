package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.editing.RenumberFootprints
import dittotrace.board.sync.ChangeId
import dittotrace.board.sync.SchematicUpdateOptions
import dittotrace.board.sync.changes
import dittotrace.board.sync.updatedFrom
import dittotrace.model.Outcome
import dittotrace.netlist.NetlistSource
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.scopeOf
import dittotrace.project.updated
import dittotrace.schematic.Schematic
import dittotrace.schematic.connectivity.Connectivity

/**
 * Gives the parts new numbers by where they are on the board in the view, and the schematic the same ones. Else the schematic would
 * have a change for each part, which takes the new numbers back.
 */
internal fun DesignDocument.numberParts() {
    val (open, place) = Pair(openBoard ?: return, board ?: return)
    when (val outcome = RenumberFootprints().applyTo(open.view.board)) {
        is Outcome.Refused -> tools.choice.refusal = outcome.reason
        is Outcome.Done -> {
            tools.choice.refusal = null
            if (outcome.design === open.view.board) return
            val source = toPlace.source()
            fun with(board: Board) = open.with(open.rules.after(board))
            val after = if (source == null) {
                with(outcome.design)
            } else {
                val options = ONLY_NUMBERS.copy(scope = project.scopeOf(place))
                val schematic = source.updatedFrom(outcome.design, options).schematic
                val numbered = with(outcome.design).beside(schematic)
                with(netsNamedAnew(numbered.project, place, sourceOf(schematic), netChanges(project, place, source))).beside(schematic)
            }
            change("Number the parts", after)
        }
    }
}

/** The board at [place], where nets that are called after a part have its new number. Changes that waited before go on to wait. */
private fun DesignDocument.netsNamedAnew(project: Project, place: ProjectBoard, source: NetlistSource, before: Set<ChangeId>): Board =
    project.updated(source, inStep.libraries(), InStep.MATCH, listOf(place)) { _, id -> id.kind == ChangeId.Kind.NET && id !in before }
        .getValue(place).board

private fun DesignDocument.netChanges(project: Project, place: ProjectBoard, source: NetlistSource): Set<ChangeId> =
    project.updated(source, inStep.libraries(), InStep.MATCH, listOf(place)).getValue(place).notes.changes()
        .mapTo(HashSet()) { it.id }

/** What the nets and parts of [schematic] are. */
internal fun sourceOf(schematic: Schematic) = NetlistSource(schematic, Connectivity(ComputerClock).update(schematic), ComputerClock)

private val ONLY_NUMBERS = SchematicUpdateOptions(
    updatesFootprints = false,
    updatesValues = false,
    updatesAttributes = false,
    swapsUnits = false,
)
