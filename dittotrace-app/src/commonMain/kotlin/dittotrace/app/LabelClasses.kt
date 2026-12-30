package dittotrace.app

import dittotrace.project.Project
import dittotrace.project.withLabelClasses
import dittotrace.project.withSchematic
import dittotrace.schematic.Field
import dittotrace.schematic.Label
import dittotrace.schematic.connectivity.Connectivity
import dittotrace.schematic.mapItems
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

/** This where labels that put their nets into the class [old] put them into [new]. */
internal fun Project.withLabelsRenamed(old: String, new: String): Project {
    val before = loadSchematic() ?: return this
    fun says(field: Field) = field.name == NET_CLASS && field.text == old
    val named = before.files.filterValues { file -> file.items.items.any { it is Label && it.fields.any { field -> says(field) } } }
    if (named.isEmpty()) return this
    val after = named.mapValues { (_, file) ->
        file.mapItems { item ->
            if (item is Label) item.copy(fields = item.fields.map { if (says(it)) it.withText(new) else it }) else item
        }
    }
    return withSchematic(before.withFiles(before.files + after))
}

/** The field of a label that puts its net into a class. */
private const val NET_CLASS = "Netclass"
