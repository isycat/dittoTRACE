package dittotrace.app

import dittotrace.project.Project
import dittotrace.project.withLabelClasses
import dittotrace.schematic.connectivity.Connectivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Has boards know the net classes that labels on the schematic give, as edits leave them. */
internal class LabelClasses {
    private val connectivity = Connectivity(ComputerClock)

    /** What [changed], an edit of [before], is with them. */
    fun after(before: Project, changed: Project): Project =
        if (changed.loadSchematic() === before.loadSchematic()) changed else changed.withLabelClasses(connectivity)
}

/** This as it is opened: its files can say what labels gave to nets long ago, or nothing of it. */
internal suspend fun Project.withLabelsRead(): Project = withContext(Dispatchers.Default) { withLabelClasses(Connectivity(ComputerClock)) }
