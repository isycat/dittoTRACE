package dittotrace.app

import dittotrace.board.FileModel
import dittotrace.board.Footprint
import dittotrace.board.fabrication.ExportStamp
import dittotrace.board.view.BoardOutline
import dittotrace.export.ExportKind
import dittotrace.export.ExportSet
import dittotrace.export.ExportSettings
import dittotrace.export.ExportSource
import dittotrace.export.PlannedFile
import dittotrace.export.archiveName
import dittotrace.geometry.Box
import dittotrace.parts.PartsLine
import dittotrace.parts.PartsList
import dittotrace.parts.PartsSource
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.withNewBoard
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.SchematicTexts
import dittotrace.schematic.pdf.SchematicSource
import kotlin.time.Clock

/** A design as one of its variants has it, ready to be exported. */
internal class Exportable(
    val open: OpenBoard,
    val hasBoard: Boolean,
    val variants: List<String>,
    val variant: String,
    val source: ExportSource,
) {
    /** What the ZIP file with the whole set has after the name of the design: the revision of the board, and its variant. */
    val addition: String = archiveName(source).removeSuffix(".zip").removePrefix(source.board.facts.view.texts.project.name)

    /** How large the board is. */
    val size: Box = BoardOutline.of(open.view.board).area.box

    /** What to make by [settings] of these [kinds]. */
    fun plan(settings: ExportSettings, kinds: Set<ExportKind>, isWholeSet: Boolean): ExportPlan {
        val made = if (hasBoard) kinds else kinds intersect WITHOUT_BOARD
        val choice = settings.copy(hasFolders = settings.hasFolders && isWholeSet).choice(open.view.board, made)
            // Which fonts are missing is asked about before anything is made.
            .copy(takesOtherFonts = true)
        val stamp = ExportStamp(Clock.System.now().toString().substringBefore('.').removeSuffix("Z") + "Z", VERSION)
        val parts = source.parts?.let { PartsList(it, settings.parts.options) }
        return ExportPlan(ExportSet(source, choice, stamp), parts?.lines.orEmpty().map(::ListedParts))
    }

    companion object {
        const val VERSION = "0.1"
        private val WITHOUT_BOARD = setOf(ExportKind.PARTS_LIST, ExportKind.SCHEMATIC_PDF)

        /** Reads [project] with its [board] for the [variant], or for that which the board is laid out for. This takes a while. */
        fun of(project: Project, board: ProjectBoard?, variant: String?): Exportable {
            val design = if (board == null) project.withNewBoard("Board") else project
            val head = board ?: design.head.boards.first()
            val read = OpenBoard.of(design, head)
            // Areas that still have the copper of before would be made as they no longer are.
            val open = read.filled() ?: read
            val wanted = variant ?: head.scope.variant
            val rules = if (wanted == head.scope.variant) {
                open.rules
            } else {
                open.project.openBoard(open.board, ComputerClock, wanted).rules
            }
            val schematic = project.loadSchematic()
            val names = (open.view.board.variants.keys + schematic?.settings?.variants?.keys.orEmpty()).distinctBy { it.lowercase() }
            val source = ExportSource(
                rules,
                schematic?.let { PartsSource(SchematicTexts(PlacedSymbols(it, wanted), ComputerClock)) },
                schematic?.let { SchematicSource(it, ComputerClock, wanted) },
            )
            return Exportable(open, board != null, names, wanted, source)
        }
    }

    /** The files with models of parts that the board does not have itself, as its footprints name them. */
    val modelPaths: Set<String> by lazy {
        val paths = HashSet<String>()
        open.view.board.items.forEach { _, item -> if (item is Footprint) item.models.mapNotNullTo(paths) { (it as? FileModel)?.path } }
        paths
    }

    /** This with the [models] of its parts. */
    fun withModels(models: Map<String, ByteArray>): Exportable =
        Exportable(open, hasBoard, variants, variant, ExportSource(source.board, source.parts, source.schematic, models::get))
}

/** The files that are to be made, and the lines of the parts list. */
internal class ExportPlan(val set: ExportSet, val parts: List<ListedParts>) {
    val files: List<PlannedFile> get() = set.files
    val partCount: Int get() = parts.sumOf { it.count }
}

/** The same parts on one line, as the dialog shows them. */
internal class ListedParts(val count: Int, val value: String, val names: String, val size: String) {
    constructor(line: PartsLine) :
        this(line.quantity, line.text("Value"), line.references.joinToString(), packageOf(line.text("Footprint")))
}

/** The short name of the package that a [footprint] is for, as `0402` of `Capacitor_SMD:C_0402_1005Metric`. */
internal fun packageOf(footprint: String): String {
    val name = footprint.substringAfterLast(':')
    CHIP.find(name)?.let { return it.groupValues[1] }
    val words = name.split('_')
    // Letters as `C` or `CP` in front only say which kind of part it is.
    return words.firstOrNull { it.length > KIND_LETTERS } ?: name
}

private const val KIND_LETTERS = 2
private val CHIP = Regex("_([0-9]{4,5})_[0-9]{4,5}Metric")
