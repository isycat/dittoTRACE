package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Text
import dittotrace.app.NewerPart.Companion.inPlaceOf
import dittotrace.board.Footprint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Holds the [parts] of [open] against what their libraries have by now, and takes that over: at once if it [isUpdate], or when asked. */
internal class LibraryJob(
    private val document: DesignDocument,
    private val open: OpenBoard,
    private val parts: Map<Int, Footprint>,
    val isUpdate: Boolean,
) : BoardJob {
    /** What a part has in its library, and how that differs. */
    class Found(val handle: Int, val now: Footprint, val library: Footprint?, val changes: List<String>)

    /** What was found for each part, or null until the libraries are read. */
    var found: List<Found>? by mutableStateOf(null)
        private set

    override var shown: OpenBoard? by mutableStateOf(null)
        private set

    val title: String = parts.values.singleOrNull()?.reference ?: many(parts.size, "part")

    /** Why there is nothing to take over, or null while there is, or that isn't known. */
    val nothing: String?
        get() {
            val found = found ?: return null
            return when {
                found.any { it.changes.isNotEmpty() } -> null
                found.none { it.library != null } -> "The library of $title isn’t here"
                else -> "$title ${if (found.size == 1) "is" else "are"} as in the library"
            }
        }

    val hasNoLibrary: Boolean get() = found?.none { it.library != null } == true

    override val status: List<String>
        get() {
            val differences = found?.sumOf { it.changes.size } ?: return listOf("Reading the libraries")
            return listOf(nothing ?: "$title · ${many(differences, "difference")} from the library")
        }

    override suspend fun work() {
        document.shelf.take(document.project)
        val libraries = document.shelf.newest
        val board = open.view.board
        val all = withContext(Dispatchers.Default) {
            parts.map { (handle, part) ->
                val library = libraries.footprints[part.source]?.inPlaceOf(part, board, open.defaults)
                Found(handle, part, library, library?.let { NewerPart.changesOf(part, it, board) }.orEmpty())
            }
        }
        val new = all.filter { it.changes.isNotEmpty() }.associate { it.handle to checkNotNull(it.library) }
        if (new.isNotEmpty()) {
            shown = withContext(Dispatchers.Default) { NewerPart.exchanged(board, new).let { open.with(open.rules.after(it)) } }
        }
        found = all
        if (isUpdate) {
            apply(nothing)
        }
    }

    fun apply(refusal: String? = null) {
        shown?.let { document.tools.choice.keep(UPDATE, it.view.board) }
        document.tools.choice.refusal = refusal
        cancel()
    }

    override fun cancel() = document.tools.jobs.leave(this)

    @Composable
    override fun Panel() {
        if (isUpdate) return
        OneOffPanel(
            "$title and its library",
            { apply() },
            ::cancel,
            main = "Update $title",
            icon = RulesIcons.Compare,
            enabled = shown != null,
            why = "The board with it is still being made",
        ) {
            val part = found?.single() ?: return@OneOffPanel LoadingMark()
            part.library?.let { library ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Side("On the board", part.now)
                    Side("In the library", library)
                }
            }
            if (part.changes.isNotEmpty()) ItemList(part.changes.map { ListItem(it, it) }, null, {})
            nothing?.let {
                val add = NoticeAction("Libraries") { document.showRules(RulesPage.LIBRARIES) }
                NoticeBar(it, actions = listOf(add).filter { hasNoLibrary }, inPanel = true)
            }
        }
    }

    @Composable
    private fun RowScope.Side(name: String, footprint: Footprint) = Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        FootprintPreview(footprint, Modifier.fillMaxWidth())
        Text(name, color = Ditto.quietInk)
    }

    companion object {
        const val UPDATE = "Update from the library"
        const val COMPARE = "Compare with the library"
    }
}
