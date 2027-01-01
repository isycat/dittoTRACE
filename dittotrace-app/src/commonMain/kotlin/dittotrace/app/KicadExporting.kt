package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.editormodule.host.systemHost
import dittotrace.board.fabrication.ExportedFile
import dittotrace.export.ExportResult
import dittotrace.files.KicadFormat
import dittotrace.project.ExportedProject
import dittotrace.project.Loss
import dittotrace.project.NotCarried
import dittotrace.project.Project
import dittotrace.project.toKicad
import kotlinx.coroutines.withContext
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.shown

/** What the Export dialog knows of the projects that KiCad gets of [design], one for each board. */
internal class KicadExporting(
    private val design: DesignDocument,
    /** Whether it all goes into one ZIP file, as a browser that writes to no directory only downloads files. */
    val isPacked: Boolean = !writesDirectories,
    private val store: () -> FileStore,
) {
    var format: KicadFormat by mutableStateOf(KicadFormat.KICAD_11)
        private set
    private var made: Pair<KicadFormat, KicadPlan>? by mutableStateOf(null)

    /** What is made for the version that is chosen, or null until that is worked out. */
    val plan: KicadPlan? get() = made?.takeIf { it.first == format }?.second

    /** Why it can't be made, or null where nothing is known to be in the way. */
    var problem: String? by mutableStateOf(null)
        private set
    val place = KicadPlace(design, store)

    /** The design with the copper of all areas, which KiCad does not work out by itself when it opens a board. */
    private var filled: Project? = null

    fun choose(format: KicadFormat) {
        this.format = format
    }

    suspend fun lookAhead() {
        if (plan != null) return
        val format = format
        val project = filled ?: design.project
        attempt {
            withContext(Background) {
                val whole = filled ?: project.withAllCopper().also { filled = it }
                KicadPlan(whole, whole.toKicad(format))
            }
        }.onSuccess {
            made = format to it
            problem = null
        }.onFailure { problem = it.message ?: it::class.simpleName }
    }

    /** Why it can't go where it is to go, or null where nothing is known to be in the way. */
    val whyNotThere: String?
        get() = if (isPacked) null else place.problem ?: KicadPlace.CHOOSE.takeIf { place.directory == null }

    /** How many of the files are there already. A download replaces none. */
    suspend fun countThere(): Int {
        if (isPacked) return 0
        val target = place.directory ?: return 0
        return plan?.exported?.files?.keys?.count { store().kind(target.inside(it)) != null } ?: 0
    }

    /** What writes the files, or null while it isn't known which or where. Those that are packed go into [zip]. */
    fun run(zip: FilePath): ExportRun? {
        val exported = plan?.exported ?: return null
        val files = exported.files.map { (path, bytes) -> ExportedFile(path, bytes) }
        val making = Making(files.size) { _, _ -> ExportResult(files, emptyList()) }
        if (isPacked) return ExportRun(design, making, ToFile(store(), zip, isPacked = true))
        val target = place.directory ?: return null
        return ExportRun(design, making, ToDirectory(store(), target, target.inside(exported.projects.first().path)))
    }
}

/** The directory that the projects for KiCad go to: beside [design], until the person says otherwise. */
internal class KicadPlace(design: DesignDocument, private val store: () -> FileStore) {
    /** The directory as typed. A page has to be given one, as the person sees none of its own. */
    var path: String by mutableStateOf(if (systemHost.downloads) "" else usualFor(design).shown)
        private set

    /** What the person chose, which is all of the computer that a page can write to. */
    private var chosen: FilePath? = null

    /** Why it can't go there, or null where nothing is known to be in the way. */
    var problem: String? by mutableStateOf(null)
        private set
    val directory: FilePath? get() = path.trim().takeIf { it.isNotEmpty() }?.let(FilePath::of)

    fun moveTo(typed: String) {
        path = typed.trim().trim('"')
        problem = null
    }

    fun choose(directory: FilePath) {
        chosen = directory
        moveTo(directory.shown)
    }

    suspend fun check() {
        val directory = directory ?: return
        val found = attempt { whyNot(directory) }.getOrElse { it.message ?: "It can't be read" }
        if (directory == this.directory) problem = found
    }

    private suspend fun whyNot(directory: FilePath): String? = when {
        systemHost.downloads && chosen?.let(directory::startsWith) != true -> CHOOSE
        store().kind(directory) == FileKind.FILE -> "There’s already a file called ${directory.name}"
        else -> null
    }

    companion object {
        const val CHOOSE = "Choose directory"

        /** Never in the directory of a project, which has files of its own there. */
        private fun usualFor(design: DesignDocument): FilePath {
            val beside = design.file.parent?.takeUnless { design.untitled && it.parent == null } ?: systemHost.documentsDirectory()
            return beside.resolve("${design.title} KiCad")
        }
    }
}

/** What KiCad gets of [project], in the words of the dialog. */
internal class KicadPlan(private val project: Project, val exported: ExportedProject) {
    class Made(val name: String, val about: String)

    val boardCount: Int get() = project.head.boards.size

    /** The projects, by the names of their boards. */
    val projects: List<Made> = exported.projects.mapIndexed { i, made ->
        val schematic = if (i == 0) "with the schematic" else "with a copy of the schematic"
        Made(made.board?.name ?: project.head.name, "${made.path}, $schematic")
    }

    /** What KiCad has no place for, a line for each. */
    val lost: List<String> = exported.notCarried.mapNotNull(::inWords).distinct()

    private fun inWords(lost: NotCarried): String? {
        val board = project.head.boards.find { it.file == lost.where }?.name ?: project.head.name
        return when (lost.loss) {
            // The projects are listed already.
            Loss.OWN_PROJECT -> null
            Loss.LOCK -> "Lock on $board"
            Loss.SCOPE -> "Only for a part or variant, $board"
            Loss.OWN_NETS -> "The board's own nets, $board"
            Loss.BOARD_CHANGES -> "Changes made on the board, $board"
            Loss.LENGTHS_THROUGH_RESISTORS -> "Equal lengths through resistors, $board"
            Loss.RULE -> "Rule \"${lost.name}\", not read by KiCad 10"
            Loss.OTHER -> lost.what
        }
    }
}

/** To the directory [target] in [files], where [first] is what KiCad opens. */
private class ToDirectory(private val files: FileStore, private val target: FilePath, private val first: FilePath) : ExportGoal {
    override val doing get() = "Exporting ${target.name}"
    override val failed get() = "The export did not finish"
    override val again get() = "Export again"
    override val show: ((onFailure: (String) -> Unit) -> Unit)?
        get() = { onFailure: (String) -> Unit -> systemHost.reveal(first, onFailure) }.takeIf { systemHost.hasFileManager }

    override val open: ((onFailure: (String) -> Unit) -> Unit)?
        get() = openOutside?.let { open -> { onFailure: (String) -> Unit -> open(first, onFailure) } }

    override fun done(count: Int) = "Exported ${many(count, "file")}"

    override suspend fun take(made: List<ExportedFile>, onFailure: (String) -> Unit) {
        for (file in made) files.write(target.inside(file.name), file.content)
    }
}

private fun FilePath.inside(path: String): FilePath = path.split('/').fold(this, FilePath::resolve)

/** This with the copper of the areas of all boards. A locked board stays as it is. */
private fun Project.withAllCopper(): Project = head.boards.filterNot { it.isLocked }.fold(this) { project, board ->
    if (project.hasCopper(board)) project else OpenBoard.of(project, board).filled()?.project ?: project
}
