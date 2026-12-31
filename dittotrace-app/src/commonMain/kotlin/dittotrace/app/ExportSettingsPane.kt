package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.LabelColumn
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tooltip
import com.isycat.editormodule.host.systemHost
import dittotrace.board.fabrication.ExcellonFormat
import dittotrace.board.fabrication.StartPoint
import dittotrace.export.ExportKind
import dittotrace.export.LayerKind
import dittotrace.model.Layer
import kotlinx.coroutines.launch

/** How what is chosen at the left is made, with a look at it beside or under the settings. */
@Composable
internal fun ExportSettingsPane(asked: Exporting) {
    if (asked.page == ExportPage.PARTS) {
        return Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
            PropertyRows(column = rowNames()) { PartsRows(asked) }
            ListedPartsTable(asked.plan?.parts.orEmpty(), Modifier.weight(1f).padding(top = 14.dp))
        }
    }
    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), Arrangement.spacedBy(28.dp)) {
        ScrollColumn(Modifier.weight(1f)) {
            PropertyRows(Modifier.padding(vertical = 20.dp), rowNames()) { Rows(asked) }
        }
        if (asked.page.hasLayers(asked)) LayerPreview(asked, Modifier.padding(top = 20.dp))
    }
}

/** The names of rows in Export and Print, which stand wider than in panels. */
@Composable
internal fun rowNames(): LabelColumn = remember { LabelColumn(ROW_NAMES) }

private val ROW_NAMES = 120.dp

/** Rows of a dialog under a [name], which don't fold. */
@Composable
internal fun RowsSection(name: String, rows: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
    Box(Modifier.heightIn(min = 24.dp), Alignment.CenterStart) { Text(name, style = Ditto.type.heading) }
    Column(Modifier.padding(top = Ditto.sizes.gap), Arrangement.spacedBy(Ditto.sizes.gap), content = rows)
}

/** Whether the layers of the board are looked at beside the settings. */
private fun ExportPage.hasLayers(asked: Exporting) = asked.exportable?.hasBoard == true && this != ExportPage.KICAD &&
    (this != ExportPage.PDF || asked.showsLayers)

@Composable
private fun ColumnScope.Rows(asked: Exporting) = when (asked.page) {
    ExportPage.WHOLE_SET -> SetRows(asked)
    ExportPage.GERBERS -> GerberRows(asked)
    ExportPage.IPC -> IpcRows(asked)
    ExportPage.PARTS -> PartsRows(asked)
    ExportPage.PLACEMENT -> PlacementRows(asked)
    ExportPage.DRAWING -> DrawingRows(asked)
    ExportPage.PDF -> PdfRows(asked)
    ExportPage.MODEL -> ModelRows(asked)
    ExportPage.KICAD -> KicadRows(asked.kicad)
}

@Composable
private fun FileRow(asked: Exporting) {
    val scope = rememberCoroutineScope()
    val askForFile = fileToSaveAsked()
    PropertyRow("File", tip = if (systemHost.downloads) "" else asked.file.target.toString()) {
        Field(asked.file.name, asked.file::rename, "File", Modifier.weight(1f))
        if (askForFile != null) {
            IconButton(DittoIcons.FolderOpen, "Choose where", {
                scope.launch { askForFile("Export", asked.file.target, asked.page.words)?.let(asked.file::choose) }
            })
        }
    }
}

@Composable
private fun VariantRow(asked: Exporting) {
    val variants = asked.exportable?.variants.orEmpty()
    PropertyRow("Variant") {
        SelectField(
            listOf(Option("", "Full board")) + variants.map { Option(it, it) },
            asked.shownVariant,
            asked::chooseVariant,
            "Variant",
            Modifier.weight(1f),
        )
    }
}

/** Two ways to have something, of which the first is meant by [isFirst]. */
@Composable
private fun EitherRow(name: String, first: String, second: String, isFirst: Boolean, onChoose: (Boolean) -> Unit) = PropertyRow(name) {
    ButtonGroup(listOf(Choice(true, first), Choice(false, second)), isFirst, onChoose, Modifier.weight(1f), fill = true)
}

@Composable
private fun StartRow(asked: Exporting) = PropertyRow("Start point") {
    SelectField(
        StartPoint.entries.map { Option(it, it.words) },
        asked.choices.settings.start,
        { asked.set { copy(start = it) } },
        "Start point",
        Modifier.weight(1f),
    )
}

private val StartPoint.words
    get() = when (this) {
        StartPoint.SHEET -> "Corner of the page"
        StartPoint.BOARD_ORIGIN -> "Drill and place origin"
        StartPoint.BOTTOM_LEFT -> "Bottom left of the board"
    }

@Composable
private fun SetRows(asked: Exporting) {
    FileRow(asked)
    VariantRow(asked)
    RowsSection("In the set") {
        val settings = asked.choices.settings
        for ((kinds, name) in Exporting.IN_SET) {
            SwitchRow(
                name,
                settings.files.any { it in kinds },
                { isOn -> asked.set { copy(files = if (isOn) files + kinds.withTest() else files - kinds.withTest()) } },
                about = asked.inWords(kinds),
            )
        }
    }
}

/** The nets for the test of the bare board go with the Gerber files. */
private fun Set<ExportKind>.withTest() = if (ExportKind.GERBERS in this) this + ExportKind.TEST_NETLIST else this

@Composable
private fun GerberRows(asked: Exporting) {
    val settings = asked.choices.settings
    FileRow(asked)
    EitherRow("Gerber", "X2", "X1", settings.gerbers.plot.format.isExtended) { isExtended ->
        asked.set { copy(gerbers = gerbers.run { copy(plot = plot.copy(format = plot.format.copy(isExtended = isExtended))) }) }
    }
    EitherRow("File endings", "Protel", ".gbr", settings.gerbers.hasOldExtensions) {
        asked.set { copy(gerbers = gerbers.copy(hasOldExtensions = it)) }
    }
    val excellon = settings.drills.excellon
    EitherRow("Drills", "Excellon", "Gerber", excellon != null) { isExcellon ->
        val before = (asked.choices.presets[asked.choices.preset] ?: return@EitherRow).settings.drills.excellon ?: ExcellonFormat()
        asked.set { copy(drills = drills.copy(excellon = before.takeIf { isExcellon })) }
    }
    if (excellon != null) {
        EitherRow("Drill units", "mm", "inch", excellon.isMetric) {
            asked.set { copy(drills = drills.copy(excellon = excellon.copy(isMetric = it))) }
        }
    }
    StartRow(asked)
    LayerRows(asked)
    // Gerber drill files always have them apart.
    if (excellon != null) {
        RowsSection("Holes") {
            SwitchRow("Plated and bare apart", !excellon.isMerged, {
                asked.set { copy(drills = drills.copy(excellon = excellon.copy(isMerged = !it))) }
            })
        }
    }
}

@Composable
private fun LayerRows(asked: Exporting) {
    val board = asked.exportable?.open?.view?.board ?: return
    val chosen = asked.choices.settings.layers
    RowsSection("Layers") {
        for (kind in LayerKind.entries) {
            val layers = LayerKind.layers(board, setOf(kind))
            val count = (0 until Layer.COUNT).count { Layer(it) in layers }
            val name = if (kind == LayerKind.OUTLINE) "Board outline" else "${kind.words}, $count"
            SwitchRow(name, kind in chosen, { isOn -> asked.set { copy(layers = if (isOn) this.layers + kind else this.layers - kind) } })
        }
    }
}

private val LayerKind.words get() = name.lowercase().replaceFirstChar(Char::uppercase)

@Composable
private fun IpcRows(asked: Exporting) {
    val ipc = asked.choices.settings.ipc
    FileRow(asked)
    VariantRow(asked)
    EitherRow("Revision", "C", "B", !ipc.isRevisionB) { asked.set { copy(ipc = ipc.copy(isRevisionB = !it)) } }
    EitherRow("Units", "mm", "inch", ipc.isMetric) { asked.set { copy(ipc = ipc.copy(isMetric = it)) } }
    RowsSection("What it tells") {
        SwitchRow("Names of nets", !ipc.hidesNetNames, { asked.set { copy(ipc = ipc.copy(hidesNetNames = !it)) } })
        SwitchRow("Names of parts", !ipc.hidesReferences, { asked.set { copy(ipc = ipc.copy(hidesReferences = !it)) } })
    }
}

@Composable
private fun PartsRows(asked: Exporting) {
    val parts = asked.choices.settings.parts
    FileRow(asked)
    VariantRow(asked)
    EitherRow("Type", "CSV", "XLSX", !parts.isWorkbook) { asked.set { copy(parts = parts.copy(isWorkbook = !it)) } }
    SwitchRow("Same parts on one line", parts.options.isGrouped, {
        asked.set { copy(parts = parts.copy(options = parts.options.copy(isGrouped = it))) }
    })
}

@Composable
private fun PlacementRows(asked: Exporting) {
    val placement = asked.choices.settings.placement
    val choice = placement.choice
    FileRow(asked)
    VariantRow(asked)
    EitherRow("Type", "CSV", "Text", placement.isTable) { asked.set { copy(placement = placement.copy(isTable = it)) } }
    EitherRow("Units", "mm", "inch", placement.isMetric) { asked.set { copy(placement = placement.copy(isMetric = it)) } }
    StartRow(asked)
    RowsSection("Parts") {
        SwitchRow("On the front", choice.hasFront, { asked.set { copy(placement = placement.copy(choice = choice.copy(hasFront = it))) } })
        SwitchRow("On the back", choice.hasBack, { asked.set { copy(placement = placement.copy(choice = choice.copy(hasBack = it))) } })
        SwitchRow("With holes", !choice.withoutHoles, {
            asked.set { copy(placement = placement.copy(choice = choice.copy(withoutHoles = !it))) }
        })
    }
}

@Composable
private fun DrawingRows(asked: Exporting) {
    val drawing = asked.choices.settings.drawing
    FileRow(asked)
    RowsSection("On it") {
        SwitchRow("Holes", drawing.hasHoles, { asked.set { copy(drawing = drawing.copy(hasHoles = it)) } })
        SwitchRow("Stack", drawing.hasStack, { asked.set { copy(drawing = drawing.copy(hasStack = it)) } })
        SwitchRow("Frame and title", drawing.hasDrawingSheet, { asked.set { copy(drawing = drawing.copy(hasDrawingSheet = it)) } })
    }
}

@Composable
private fun PdfRows(asked: Exporting) {
    FileRow(asked)
    PaperRows(asked)
}

/** What of a design is on paper, and how. */
@Composable
internal fun PaperRows(asked: Exporting) {
    val pdf = asked.choices.settings.pdf
    if (asked.exportable?.hasBoard == true) {
        EitherRow("Of", "Schematic", "Layers", !asked.showsLayers) { asked.showLayers(!it) }
    }
    VariantRow(asked)
    EitherRow("Colours", "Colour", "Black", pdf.isColored) { asked.set { copy(pdf = pdf.copy(isColored = it)) } }
    SwitchRow("Frame and title", pdf.hasDrawingSheet, { asked.set { copy(pdf = pdf.copy(hasDrawingSheet = it)) } })
    if (asked.showsLayers) {
        SwitchRow("Fill the paper", pdf.fillsPaper, { asked.set { copy(pdf = pdf.copy(fillsPaper = it)) } })
        SwitchRow("Back seen from behind", pdf.mirrorsBack, { asked.set { copy(pdf = pdf.copy(mirrorsBack = it)) } })
        LayerRows(asked)
    }
}

@Composable
private fun ModelRows(asked: Exporting) {
    val model = asked.choices.settings.model
    FileRow(asked)
    VariantRow(asked)
    StartRow(asked)
    RowsSection("On the board") {
        SwitchRow("Parts", model.hasParts, { asked.set { copy(model = model.copy(hasParts = it)) } })
        val copper = if (model.copper.isShown) {
            model.copper.copy(
                tracks = false,
                pads = false,
                zones = false,
            )
        } else {
            model.copper.copy(true, true, true)
        }
        Tooltip("Makes the file much larger") {
            SwitchRow("Copper", model.copper.isShown, { asked.set { copy(model = model.copy(copper = copper)) } })
        }
        SwitchRow("Print", model.hasPrint, { asked.set { copy(model = model.copy(hasPrint = it)) } })
        SwitchRow("Mask", model.hasMask, { asked.set { copy(model = model.copy(hasMask = it)) } })
    }
}
