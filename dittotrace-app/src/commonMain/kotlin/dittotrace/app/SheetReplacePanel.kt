package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Checkbox
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField

/** What is looked for and what comes in its place, and what was found. */
@Composable
internal fun ReplacePanel(document: DesignDocument) {
    val job = document.sheetTools.replace
    LaunchedEffect(document.project, job.wanted, job.kind, job.isOnAll, document.sheets.path) {
        document.project.loadSchematic()?.let { job.look(it) }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // The panel takes the keys as it opens.
        withFrameNanos {}
        first.requestFocus()
    }
    OneOffPanel(
        "Find and replace",
        job::replace,
        job::close,
        main = if (job.count > 0) "Replace ${job.count}" else "Replace",
        icon = SheetIcons.Replace,
        enabled = job.count > 0,
    ) {
        Field(
            job.wanted,
            { job.wanted = it },
            "Find",
            Modifier.fillMaxWidth().focusRequester(first),
            placeholder = "Find",
            icon = DittoIcons.Search,
            live = true,
        )
        Field(job.new, {
            job.new = it
        }, "Replace with", Modifier.fillMaxWidth(), placeholder = "Replace with", icon = SheetIcons.Replace, live = true)
        PropertyRows {
            PropertyRow("Look in") { SelectField(KINDS, job.kind, { job.kind = it }, "Look in", Modifier.weight(1f)) }
            PropertyRow("Where") {
                SegmentedChoice(listOf(Choice(false, "This sheet"), Choice(true, "All sheets")), job.isOnAll, { job.isOnAll = it })
            }
        }
        if (job.rows.isNotEmpty()) Found(job)
    }
}

@Composable
private fun Found(job: SheetReplace) = Box(Modifier.fillMaxWidth().heightIn(max = FOUND).verticalScroll(rememberScrollState())) {
    ItemList(
        job.rows.map { row ->
            val isTaken = row.text !in job.left
            ListItem(row.text, row.text, about = row.about, picture = { Checkbox(isTaken, { job.turn(row.text, it) }, row.text) })
        },
        job.row,
        { it?.let(job::show) },
    )
}

private val KINDS: List<Option<WordKind?>> = listOf(
    Option(null, "Names, values, text"),
    Option(WordKind.NAME, "Names"),
    Option(WordKind.VALUE, "Values"),
    Option(WordKind.TEXT, "Text"),
)

private val FOUND = 280.dp
