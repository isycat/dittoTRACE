package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.isycat.editormodule.host.systemHost
import dittotrace.export.ExportKind
import dittotrace.export.ExportSettings
import dittotrace.model.Severity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.systemFiles

/** The dialog that asks what [design] is exported as, and how. */
internal class Exporting(
    val design: DesignDocument,
    val choices: ExportChoices,
    /** Whether the board is checked, as it is worth to do before it is made. */
    private val isForMaking: Boolean = true,
) {
    private val files: FileStore get() = design.context?.files ?: systemFiles

    var page: ExportPage by mutableStateOf(if (design.board == null) ExportPage.PARTS else ExportPage.GERBERS)
        private set

    /** Whether a PDF is of the layers of the board, and not of the schematic. */
    var showsLayers: Boolean by mutableStateOf(false)
        private set

    /** The variant that was asked for, or null for that which the board is laid out for. */
    var variant: String? by mutableStateOf(design.variants.chosen.ifEmpty { null })
        private set
    val shownVariant: String get() = exportable?.variant ?: variant.orEmpty()

    /** The design as it is exported, once it is read. */
    var exportable: Exportable? by mutableStateOf(null)
        private set
    var plan: ExportPlan? by mutableStateOf(null)
        private set

    /** What the whole set would have with all of its files, which its rows tell of. */
    var fullPlan: ExportPlan? by mutableStateOf(null)
        private set

    /** Why the design can't be exported, or null where nothing is known to be in the way. */
    var problem: String? by mutableStateOf(null)
        private set

    /** What a check of the board finds, which is worth knowing before it is made. */
    val problems = BoardProblems(design)

    /** The file it goes to. */
    val file = ExportFile(this)

    /** What KiCad gets, where that is what is asked for. */
    val kicad = KicadExporting(design) { files }

    /** How many files would be replaced. */
    var there: Int by mutableStateOf(0)
        private set

    /** What is asked before the files are made. */
    var question: Question? by mutableStateOf(null)
    private var answers: Set<Question> = emptySet()
    var isWaiting: Boolean by mutableStateOf(false)
        private set

    enum class Question { ERRORS, FONTS, REPLACE }

    val kinds: Set<ExportKind>
        get() = when {
            page == ExportPage.WHOLE_SET -> choices.settings.files
            page == ExportPage.PDF && showsLayers -> setOf(ExportKind.LAYERS_PDF)
            else -> page.kinds
        }

    fun turnTo(page: ExportPage) {
        this.page = page
        file.forget()
    }

    fun showLayers(isOn: Boolean) {
        showsLayers = isOn
        file.forget()
    }

    fun chooseVariant(name: String) {
        variant = name
    }

    fun set(change: ExportSettings.() -> ExportSettings) {
        choices.settings = choices.settings.change()
    }

    /** Reads the design for the variant that is asked for, and checks the board once. */
    suspend fun read() {
        val variant = variant
        val board = design.board
        val project = design.project
        attempt {
            val read = withContext(Background) { Exportable.of(project, board, variant) }
            exportable = read.withModels(files.modelsOf(read, design.directory))
            problem = null
            if (isForMaking && board != null && problems.asked == 0) {
                problems.check()
                problems.checkOn(read.open)
            }
        }.onFailure { problem = it.message ?: it::class.simpleName }
    }

    /** Works out which files there will be. */
    suspend fun lookAhead() {
        if (page == ExportPage.KICAD) return kicad.lookAhead()
        val exportable = exportable ?: return
        val settings = choices.settings
        val kinds = kinds
        val isWholeSet = page == ExportPage.WHOLE_SET
        val (made, full) = withContext(Background) {
            exportable.plan(settings, kinds, isWholeSet) to
                if (isWholeSet) {
                    exportable.plan(
                        settings,
                        IN_SET.keys.flatten().toSet() + ExportKind.TEST_NETLIST,
                        isWholeSet = true,
                    )
                } else {
                    null
                }
        }
        plan = made
        fullPlan = full
    }

    /** Begins to make the files, or asks first about what is not in [answered] and worth asking. */
    suspend fun begin(answered: Set<Question> = emptySet()) {
        if (isWaiting) return
        isWaiting = true
        try {
            if (page == ExportPage.KICAD) {
                if (!kicad.isPacked) kicad.place.check()
                if (kicad.whyNotThere != null) return
            }
            // Looks at the files first, as those that are there are asked about.
            val run = run() ?: return
            val open = questions().firstOrNull { it !in answered }
            answers = answered
            question = open
            if (open != null) return
            design.exporting = null
            run.start()
        } finally {
            isWaiting = false
        }
    }

    private fun run(): ExportRun? {
        if (page == ExportPage.KICAD) return kicad.run(file.target)
        val plan = plan ?: return null
        return ExportRun(design, Making(plan.set), ToFile(files, file.target, page.isPacked || plan.files.size > 1))
    }

    private suspend fun questions(): List<Question> {
        snapshotFlow { problems.isChecking }.first { !it }
        val isOfKicad = page == ExportPage.KICAD
        val isAsked = file.isChosen || systemHost.downloads
        there = when {
            isOfKicad -> kicad.countThere()
            !isAsked && files.kind(file.target) == FileKind.FILE -> 1
            else -> 0
        }
        return listOfNotNull(
            Question.ERRORS.takeIf { exportable?.hasBoard == true && problems.errors > 0 },
            Question.FONTS.takeIf { !isOfKicad && plan?.set?.missingFonts.orEmpty().isNotEmpty() },
            Question.REPLACE.takeIf { there > 0 },
        )
    }

    /** Goes on after a yes to the question that is asked. */
    suspend fun goOn() {
        val asked = question ?: return
        question = null
        begin(answers + asked)
    }

    fun showErrors() {
        design.exporting = null
        design.side = DesignDocument.Side.BOARD
        design.problems.check()
    }

    /** The kinds of errors in words, as `Too close, and parts overlap`. */
    val errorsInWords: String
        get() {
            val names = problems.all.filter { it.severity == Severity.ERROR }.map { it.check.words }.distinct()
            val told = names.take(TOLD).mapIndexed { i, name -> if (i == 0) name else name.replaceFirstChar(Char::lowercase) }
            return if (names.size > TOLD) "${told.joinToString()} and ${names.size - TOLD} more" else told.joinToString(", and ")
        }

    companion object {
        private const val TOLD = 2

        /** The rows of the whole set, by what each switches on and off. */
        val IN_SET: Map<Set<ExportKind>, String> = mapOf(
            setOf(ExportKind.GERBERS, ExportKind.DRILLS) to "Gerber and drills",
            setOf(ExportKind.PARTS_LIST) to "Parts list",
            setOf(ExportKind.PLACEMENT) to "Placement",
            setOf(ExportKind.DRAWING_FOR_MAKING) to "Drawing for making",
            setOf(ExportKind.MODEL) to "STEP",
        )
    }
}

/** The name and the place of the file that [asked] makes: beside the design, until the person says otherwise. */
internal class ExportFile(private val asked: Exporting) {
    /** The name that was typed, or null for that which the file has by itself. */
    private var typed: String? by mutableStateOf(null)

    /** The file the person chose, by which they were asked if there was one already. */
    private var chosen: FilePath? by mutableStateOf(null)
    val isChosen: Boolean get() = target == chosen

    val name: String get() = typed ?: usual
    private val usual: String get() = asked.page.fileName(nameOfDesign, asked.choices.settings, asked.showsLayers)
    private val nameOfDesign: String
        get() = asked.design.title + asked.exportable?.addition?.takeIf { asked.page == ExportPage.WHOLE_SET }.orEmpty()

    val target: FilePath
        get() {
            val design = asked.design
            val beside = design.directory?.takeUnless { design.untitled && it.parent == null } ?: systemHost.documentsDirectory()
            return (chosen?.parent ?: beside).resolve(name)
        }

    /** Each kind of file has a name of its own, but stays in the directory that was chosen. */
    fun forget() {
        typed = null
    }

    /** A name without an ending gets the one that its kind of file has. */
    fun rename(to: String) {
        val named = to.trim().filterNot { it in REFUSED }.trimEnd('.').ifEmpty { null }
        typed = named?.let { if ('.' in it) it else "$it.${usual.substringAfterLast('.')}" }
    }

    fun choose(file: FilePath) {
        chosen = file
        typed = file.name
    }

    private companion object {
        const val REFUSED = "*?\"<>|\\/:"
    }
}

/** What [work] gives or how it failed, whatever a platform's files throw. */
internal suspend fun <T> attempt(work: suspend () -> T): Result<T> =
    runCatching { work() }.onFailure { if (it is CancellationException) throw it }

/** The models of the parts of [design] that lie in its [home] or where their footprints say in full. */
private suspend fun FileStore.modelsOf(design: Exportable, home: FilePath?): Map<String, ByteArray> {
    val found = HashMap<String, ByteArray>()
    for (path in design.modelPaths) {
        val inProject = path.removePrefix(PROJECT_DIRECTORY).trimStart('/', '\\')
        val file = when {
            path.startsWith(PROJECT_DIRECTORY) -> home?.let { inProject.split('/', '\\').fold(it, FilePath::resolve) }
            '$' in path -> null
            else -> FilePath.of(path)
        } ?: continue
        // One that can't be read is told as missing once the files are made.
        attempt { if (kind(file) == FileKind.FILE) read(file) else null }.getOrNull()?.let { found[path] = it }
    }
    return found
}

internal const val PROJECT_DIRECTORY = "\${KIPRJMOD}"
