package dittotrace.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons
import dittotrace.export.ExportKind
import dittotrace.export.ExportSettings

/** What a design can be exported as, one after another in the list of the dialog. */
internal enum class ExportPage(
    val words: String,
    val about: String,
    val group: String,
    val icon: ImageVector,
    /** What is made for it, but for the whole set, which the person puts together. */
    val kinds: Set<ExportKind>,
    /** What its file is called after the name of the design. */
    private val called: String,
    /** Whether it can be made of a design without a board. */
    val needsNoBoard: Boolean = false,
) {
    WHOLE_SET("Whole set", "All a maker needs, one ZIP", "", ExportIcons.WholeSet, emptySet(), ".zip"),
    GERBERS(
        "Gerber and drills",
        "One ZIP",
        "Board house",
        ExportIcons.Factory,
        setOf(ExportKind.GERBERS, ExportKind.DRILLS),
        " gerber.zip",
    ),
    IPC("IPC-2581", "One file for all", "Board house", ExportIcons.Layers, setOf(ExportKind.IPC_2581), " ipc-2581.xml"),
    PARTS("Parts list", "What to buy", "Assembly", ExportIcons.PartsList, setOf(ExportKind.PARTS_LIST), " parts.csv", needsNoBoard = true),
    PLACEMENT("Placement", "Where each part goes", "Assembly", ExportIcons.Placement, setOf(ExportKind.PLACEMENT), " placement.csv"),
    DRAWING(
        "Drawing for making",
        "Sizes, holes, stack",
        "Drawings",
        ExportIcons.Drawing,
        setOf(ExportKind.DRAWING_FOR_MAKING),
        " drawing.pdf",
    ),
    PDF("PDF", "Schematic or layers", "Drawings", ExportIcons.Pdf, setOf(ExportKind.SCHEMATIC_PDF), " schematic.pdf", needsNoBoard = true),
    MODEL("STEP", "Board with its parts", "3D", DittoIcons.ViewInAr, setOf(ExportKind.MODEL), ".step"),

    /** Projects of KiCad in a directory, or in a ZIP file where a browser writes to none. [KicadExporting] makes them. */
    KICAD("KiCad", "Whole project", "Other programs", DittoIcons.Folder, emptySet(), " KiCad.zip", needsNoBoard = true),
    ;

    /** Whether its files always go into one ZIP file, however many they are. */
    val isPacked: Boolean get() = this == WHOLE_SET || this == GERBERS

    /** The name of its file for a design called [design], with these [settings]. */
    fun fileName(design: String, settings: ExportSettings, showsLayers: Boolean): String = design + when {
        this == PARTS && settings.parts.isWorkbook -> " parts.xlsx"
        this == PLACEMENT && !settings.placement.isTable -> " placement.pos"
        this == PDF && showsLayers -> " layers.pdf"
        else -> called
    }
}
