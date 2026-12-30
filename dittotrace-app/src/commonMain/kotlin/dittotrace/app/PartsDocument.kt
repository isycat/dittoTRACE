package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.TabularGroup
import com.isycat.compose.ditto.TabularState
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.HostDocuments
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Schematic
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult
import toolkit.ui.model.UndoStack

/** All parts of a [design] in one table, in a tab of its own. They are saved and undone with it. */
internal class PartsDocument(internal val design: DesignDocument) : EditorDocument {
    private val store: Preferences? = if (design.context == null) null else Preferences.shared()
    private var read: Pair<Schematic, List<TablePart>>? = null

    /** All parts, as the design has them now. */
    val parts: List<TablePart>
        get() {
            val schematic = design.project.loadSchematic() ?: return emptyList()
            return read?.takeIf { it.first === schematic }?.second ?: TablePart.of(schematic).also { read = schematic to it }
        }

    /** The parts that are picked and still there. */
    var picked: Set<PartKey> by mutableStateOf(emptySet())
    var filter: String by mutableStateOf("")
    var grouping: PartsGrouping by mutableStateOf(PartsGrouping.VALUE)
    val state = TabularState()

    /** The fields that have a column beside the usual ones. */
    var columns: List<String> by mutableStateOf(store?.read(COLUMNS).orEmpty().lines().filter { it.isNotEmpty() })
        private set

    /** Shows a column for [field], or takes it away. */
    fun turn(field: String) {
        columns = if (field in columns) columns - field else columns + field
        store?.write(COLUMNS, columns.joinToString("\n"))
    }

    /** What can be a column: what any part says, and the number by which parts are ordered. */
    val fields: List<String> get() = (parts.flatMapTo(LinkedHashSet()) { it.ownFields } + ORDERING + columns).distinct()

    /** What is said against a new field called [name], or null. */
    fun fieldProblem(name: String): String? {
        val wanted = name.trim()
        val isUsual = USUAL.any { it.equals(wanted, ignoreCase = true) } || PartFact.entries.any { it.isCalled(wanted) }
        return when {
            isUsual -> "The table has that already"
            fields.any { it.equals(wanted, ignoreCase = true) } -> "There is one with this name"
            else -> null
        }
    }

    /** Those of [parts] that the filter leaves, in their groups. */
    fun groups(parts: List<TablePart>): List<TabularGroup<TablePart>> {
        val wanted = plain(filter).lowercase()
        val left = parts.filter { part ->
            val said =
                listOf(part.reference, part.value, part.footprint, part[PartFact.MAKER], part[PartFact.NUMBER]) + columns.map { part[it] }
            wanted.isEmpty() || said.any { wanted in plain(it).lowercase() }
        }
        // The largest group first, and those of one size by their names.
        return left.groupBy { plain(grouping.of(it)) }.values.map { TabularGroup(grouping.of(it.first()), it) }
            .sortedWith(compareBy({ -it.rows.size }, { it.name }))
    }

    override val file: FilePath get() = design.file
    override val untitled: Boolean get() = design.untitled
    override val title: String get() = "${design.title} parts"
    override val icon: ImageVector get() = PartIcons.Table
    override val undo: UndoStack get() = design.undo

    /** The tab of the design asks about what is unsaved. */
    override val dirty: Boolean get() = false

    override fun snapshot(): DocumentSnapshot? = design.snapshot()

    @Composable
    override fun Content(modifier: Modifier) = PartsTable(this, modifier)

    private companion object {
        const val COLUMNS = "dittotrace-parts-columns"
        const val ORDERING = "LCSC"

        /** The fields that every part has, by all their names. */
        val USUAL = listOfNotNull("Part", FieldKind.REFERENCE.fixedName, FieldKind.VALUE.fixedName, FieldKind.FOOTPRINT.fixedName)
    }
}

/** What the parts in the table are grouped by. */
internal enum class PartsGrouping(val title: String, val of: (TablePart) -> String) {
    VALUE("Grouped by value", { it.group }),
    FOOTPRINT("Grouped by footprint", { packageOf(it.footprint).ifEmpty { "No footprint" } }),
    MAKER("Grouped by maker", { it[PartFact.MAKER].ifEmpty { "No maker" } }),
    SHEET("Grouped by sheet", { it.sheet }),
    NONE("Not grouped", { "" }),
}

/** [text] so that `100nF` is found where `100 nF` stands. Large letters count in units, as in mΩ and MΩ, so they stay. */
private fun plain(text: String): String = text.filterNot { it.isWhitespace() }.replace('µ', 'u').replace('μ', 'u')
    .let { if (it.firstOrNull()?.isDigit() == true) it else it.lowercase() }

/** Shows [part] on the sheet that it is on, chosen, in the tab of the design. */
internal fun DesignDocument.showPart(part: TablePart) {
    side = DesignDocument.Side.SCHEMATIC
    sheets.path = part.key.sheet
    sheets[part.key.sheet].point(listOf(part))
    context?.show(this)
}

private fun SheetSight.point(parts: List<TablePart>) =
    choose(parts.mapTo(LinkedHashSet()) { it.key.item }, parts.map { SheetPart(it.key, it.reference, it.value) })

/** Chooses [parts] on the board where that is in front, and else on all sheets that they are on. */
internal fun DesignDocument.choose(parts: List<TablePart>) {
    val open = openBoard
    if (side == DesignDocument.Side.BOARD && open != null) {
        tools.choice.choose(open.footprintsOf(parts.flatMapTo(HashSet()) { it.onBoard }))
    } else {
        val bySheet = parts.groupBy { it.key.sheet }
        bySheet.forEach { (path, all) -> sheets[path].point(all) }
        side = DesignDocument.Side.SCHEMATIC
        if (sheets.shown?.view?.path !in bySheet) sheets.path = bySheet.keys.firstOrNull()
    }
    context?.show(this)
}

/** The parts of the design in front, and those of one value together. */
internal fun partsFound(state: HostDocuments): List<SearchResult> {
    val design = when (val front = state.front) {
        is DesignDocument -> front
        is PartsDocument -> front.design
        else -> return emptyList()
    }
    val parts = design.partsTable.parts
    val together = parts.filter { it.value.isNotEmpty() }.groupBy { plain(it.value) }.values.filter { it.size > 1 }.flatMap { all ->
        val value = all.first().value
        listOf(
            SearchResult("Select ${all.size} parts with value $value", "", SearchKind.COMMAND, ToolIcons.Area) { design.choose(all) },
            SearchResult("Show $value in the parts table", many(all.size, "part"), SearchKind.COMMAND, PartIcons.Table, leads = false) {
                design.partsTable.filter = value
                design.showParts()
            },
        )
    }
    val single = parts.map { part ->
        SearchResult(
            listOf(part.reference, part.about).filter(String::isNotEmpty).joinToString(),
            part.sheet,
            SearchKind.ENTITY,
            PartIcons.Part,
            verb = "show",
            what = "Part",
            leads = false,
        ) {
            design.choose(listOf(part))
        }
    }
    return together + single
}
