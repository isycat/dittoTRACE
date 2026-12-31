package dittotrace.app

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.Text
import dittotrace.board.fabrication.ExportedFile
import toolkit.files.FilePath
import toolkit.ui.OverWindow

/** What is asked before [design] is printed: the sheets where these are in the view, and else the layers of its board. */
internal fun toPrint(design: DesignDocument): Exporting = Exporting(design, ExportChoices(), isForMaking = false).also {
    it.turnTo(ExportPage.PDF)
    it.showLayers(design.side.showsBoard && design.board != null)
}

/** Asks what of a design is printed, and how it looks on paper. */
@Composable
internal fun PrintDialog(asked: Exporting) {
    val design = asked.design
    val files = asked.plan?.files.orEmpty()
    LaunchedEffect(asked.variant) { asked.read() }
    LaunchedEffect(asked.kinds, asked.choices.settings, asked.exportable) { asked.lookAhead() }
    OverWindow {
        Dialog("Print", "Print", {
            asked.print()
        }, { design.printing = null }, width = 440.dp, enabled = files.isNotEmpty(), why = "Nothing is chosen to print") {
            ScrollColumn(Modifier.heightIn(max = 560.dp)) { PropertyRows(column = rowNames()) { PaperRows(asked) } }
            asked.problem?.let { Text(it, Modifier.padding(top = 8.dp), color = Ditto.colors.error, lines = 2) }
        }
    }
}

/** Makes the pages and hands them on, while the person works on. */
internal fun Exporting.print() {
    val set = plan?.set?.takeIf { it.files.isNotEmpty() } ?: return
    design.printing = null
    ExportRun(design, Making(set), ToPaper).start()
}

/** To the printer, by way of what shows PDF files here. */
private object ToPaper : ExportGoal {
    override val doing get() = "Preparing to print"
    override val failed get() = "Nothing was printed"
    override val again get() = "Print again"

    override fun done(count: Int) = HANDED_ON

    override suspend fun take(made: List<ExportedFile>, onFailure: (String) -> Unit) {
        val file = made.single()
        printPdf(file.name.substringAfterLast('/'), file.content, onFailure)
    }
}

/** What a person reads once the pages are handed on. */
internal expect val HANDED_ON: String

/** Opens a file in the program that the person has for its type, and tells why where it can't. Null where files are only downloaded. */
internal expect val openOutside: ((file: FilePath, onFailure: (String) -> Unit) -> Unit)?

/** Has the computer ask how the PDF file called [name] is printed. [onFailure] hears why it could not. */
internal expect suspend fun printPdf(name: String, content: ByteArray, onFailure: (String) -> Unit)

/** Clears away what earlier runs have made for printing, without holding up the window. */
internal expect fun clearPrinted()
