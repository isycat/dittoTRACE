package dittotrace.app

import dittotrace.project.Project
import dittotrace.project.ProjectBoard

/** The last boards that were worked on. Undo goes back to them, as it takes seconds to read a large board again. */
internal class BoardsBefore {
    private val kept = ArrayDeque<OpenBoard>()

    fun keep(open: OpenBoard) {
        kept += open
        if (kept.size > MOST) kept.removeFirst()
    }

    /** The [board] of [project], where that state of it was in the view a short while ago. */
    fun of(project: Project, board: ProjectBoard): OpenBoard? = kept.lastOrNull { it.project === project && it.board.file == board.file }

    private companion object {
        /** How many are kept. They share all that is the same. */
        const val MOST = 24
    }
}
