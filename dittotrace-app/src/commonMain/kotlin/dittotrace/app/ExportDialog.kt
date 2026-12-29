package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.AnswerRow
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.DialogKind
import com.isycat.compose.ditto.DialogKinds
import com.isycat.compose.ditto.DialogKindsWidth
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.ListDialogFrame
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Text
import dittotrace.painting.FlatEye
import kotlinx.coroutines.launch
import toolkit.ui.OverWindow
import kotlin.math.roundToInt

/** Asks what the design is exported as: what at the left, how at the right, and all of it at once by a preset. */
@Composable
internal fun ExportDialog(asked: Exporting) {
    val scope = rememberCoroutineScope()
    val design = asked.design
    val begin: () -> Unit = { if (asked.canBegin) scope.launch { asked.begin() } }
    LaunchedEffect(asked.variant) { asked.read() }
    LaunchedEffect(asked.page, asked.kinds, asked.choices.settings, asked.exportable) { asked.lookAhead() }
    OverWindow {
        ListDialogFrame(
            "Export",
            { design.exporting = null },
            Modifier.width(960.dp).heightIn(max = 712.dp).fillMaxHeight(),
            listWidth = DialogKindsWidth,
            onEnter = begin,
            heading = { PresetChoice(asked.choices) },
            answers = {
                AnswerRow(asked.mainWords, begin, onCancel = {
                    design.exporting = null
                }, enabled = asked.canBegin, busy = asked.isWaiting, why = asked.whyNot) { Facts(asked) }
            },
            list = {
                val hasBoard = design.board != null
                val kinds = ExportPage.entries.map { DialogKind(it, it.words, it.icon, it.about, it.group, hasBoard || it.needsNoBoard) }
                DialogKinds(kinds, asked.page, asked::turnTo)
            },
        ) { ExportSettingsPane(asked) }
        Asked(asked) { scope.launch { asked.goOn() } }
    }
}

private val Exporting.canBegin: Boolean get() = !isWaiting && !plan?.files.isNullOrEmpty()

private val Exporting.whyNot: String
    get() = problem ?: if (plan == null) "The files are still being worked out" else "Nothing is chosen to export"

private val Exporting.mainWords: String
    get() {
        val plan = plan ?: return "Export"
        return when {
            page == ExportPage.PARTS -> "Export ${many(plan.parts.size, "line")}"
            page.isPacked -> "Export ${many(plan.files.size, "file")}"
            else -> "Export"
        }
    }

@Composable
private fun PresetChoice(choices: ExportChoices) {
    var isNaming by remember { mutableStateOf(false) }
    val isShipped = choices.isShipped
    val isChanged = choices.isChanged
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Preset", color = Ditto.colors.onSurfaceVariant)
        Spacer(Modifier.width(2.dp))
        val changed = Option(CHANGED, "Changed from ${choices.preset}").takeIf { isChanged }
        val presets = choices.presets
        val options = presets.all.mapIndexed { i, one ->
            Option(one.name, one.name, line = i > 0 && i == presets.all.size - presets.own.size)
        }
        SelectField(
            listOfNotNull(changed) + options,
            if (isChanged) CHANGED else choices.preset,
            { if (it != CHANGED) choices.choose(it) },
            "Preset",
            Modifier.width(214.dp),
        )
        IconButton(DittoIcons.ContentCopy, "Save these settings as a preset of your own", choices::copy)
        IconButton(DittoIcons.Edit, "Rename", {
            isNaming = true
        }, enabled = !isShipped, why = "it is shipped and keeps its name")
        IconButton(DittoIcons.Delete, "Remove", choices::remove, enabled = !isShipped, why = "it is shipped and stays")
        Spacer(Modifier.width(8.dp))
    }
    if (isNaming) PresetNaming(choices.presets, choices.preset, choices::rename) { isNaming = false }
}

/** What is worth knowing of the design before it is made. */
@Composable
private fun RowScope.Facts(asked: Exporting) {
    val problem = asked.problem
    val plan = asked.plan
    if (problem != null || plan == null) {
        val words = problem ?: if (asked.exportable == null) "Reading the design" else "Working out the files"
        val colour = if (problem != null) Ditto.colors.error else Ditto.colors.onSurfaceVariant
        return Text(words, Modifier.weight(1f), color = colour, lines = 2)
    }
    if (asked.page == ExportPage.PARTS) {
        plan.let { Text("${many(it.partCount, "part")}, ${many(it.parts.size, "line")}", color = Ditto.colors.onSurfaceVariant) }
        return
    }
    val found = asked.problems.all.size
    if (found > 0) Button(many(found, "problem"), asked::showErrors, kind = ButtonKind.Text, icon = DittoIcons.Warning)
    val design = asked.exportable?.takeIf { it.hasBoard } ?: return
    val size = design.size
    val layers = design.open.view.board.layers.copperCount
    Text("${inTenths(size.width)} × ${inTenths(size.height)} mm, ${many(layers, "layer")}", color = Ditto.colors.onSurfaceVariant)
}

/** A length in millimetres with a tenth where it has one. */
private fun inTenths(length: Long): String {
    val tenths = (length * TENTHS / FlatEye.BOARD_UNITS).roundToInt()
    return if (tenths % TENTHS == 0) "${tenths / TENTHS}" else "${tenths / TENTHS}.${tenths % TENTHS}"
}

private const val TENTHS = 10

/** What is asked before anything is made. */
@Composable
private fun Asked(asked: Exporting, onYes: () -> Unit) {
    val leave = { asked.question = null }
    when (asked.question) {
        null -> return
        Exporting.Question.ERRORS -> OverWindow {
            Dialog(
                "Export with ${many(asked.problems.errors, "error")}?",
                "Show errors",
                asked::showErrors,
                leave,
                about = asked.errorsInWords,
                aside = { Button("Export anyway", onYes) },
            )
        }
        Exporting.Question.FONTS -> OverWindow {
            val fonts = asked.plan?.set?.missingFonts.orEmpty().sorted().joinToString()
            Dialog(
                "Export with other fonts?",
                "Export",
                onYes,
                leave,
                about = "This computer doesn’t have $fonts, so texts will look different",
            )
        }
        Exporting.Question.REPLACE -> OverWindow {
            Dialog("Replace ${asked.file.name}?", "Replace", onYes, leave, about = "There’s already a file with this name", deletes = true)
        }
    }
}
