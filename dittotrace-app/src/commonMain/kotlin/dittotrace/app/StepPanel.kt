package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Checkbox
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.Tone

/** What is other on the schematic and on its boards, and which of them is to follow. */
@Composable
internal fun StepPanel(job: StepJob) = OneOffPanel(
    "Match schematic and ${if (job.hasSeveral) "boards" else "board"}",
    job::apply,
    job::cancel,
    main = job.main,
    icon = RulesIcons.Update,
    enabled = job.canApply,
) {
    if (!job.isReady) return@OneOffPanel LoadingMark()
    SegmentedChoice(
        listOf(Choice(true, if (job.hasSeveral) "To the boards" else "To the board"), Choice(false, "To the schematic")),
        job.isToBoards,
        job::turn,
        Modifier.fillMaxWidth(),
        fill = true,
    )
    if (job.hasSeveral) {
        Section("Boards") { BoardsToMatch(job) }
        Section("Changes") { Changes(job) }
    } else {
        Changes(job)
    }
    if (job.missing > 0) {
        NoticeBar(
            "${many(job.missing, "part")} can\u2019t be added",
            tone = Tone.Warning,
            about = "No library has a footprint for ${if (job.missing == 1) "it" else "them"}",
            inPanel = true,
        )
    }
}

@Composable
private fun BoardsToMatch(job: StepJob) = ItemList(
    job.boards.map { board ->
        ListItem(board.file, board.name, about = job.about(board), picture = {
            Checkbox(job.isTicked(board), { job.tick(board, it) }, board.name, enabled = !board.isLocked)
        })
    },
    null,
    {},
)

@Composable
private fun Changes(job: StepJob) {
    if (job.rows.isEmpty()) return EmptyState("Nothing to change", Modifier.fillMaxWidth().padding(vertical = 12.dp))
    Box(Modifier.fillMaxWidth().heightIn(max = CHANGES).verticalScroll(rememberScrollState())) {
        ItemList(
            job.rows.map { row ->
                ListItem(row.title, row.title, about = row.about, picture = { Checkbox(job.isOn(row), { job.turn(row, it) }, row.title) })
            },
            null,
            { title -> job.rows.find { it.title == title }?.at?.let(job::lookAt) },
        )
    }
}

private val CHANGES = 280.dp
