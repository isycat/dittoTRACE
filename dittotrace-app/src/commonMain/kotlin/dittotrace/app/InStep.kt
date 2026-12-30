package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import dittotrace.board.Board
import dittotrace.board.checks.FootprintLibraries
import dittotrace.board.sync.BoardScope
import dittotrace.board.sync.BoardUpdate
import dittotrace.board.sync.BoardUpdateOptions
import dittotrace.model.LibraryId
import dittotrace.model.Lookup
import dittotrace.model.Severity
import dittotrace.netlist.NetlistSource
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.scopeOf
import dittotrace.project.updated
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A [content] of a board and all that [update] would change to have it as the schematic of [source] says. */
internal class BoardStep(val content: Board, val source: NetlistSource, val scope: BoardScope, val update: BoardUpdate) {
    val words = StepWords(content, update)
    val rows: List<StepRow> get() = words.toBoard

    /** How many parts can't come onto the board. That a part on it has a footprint which no library knows is no fault. */
    val missing: Int get() = update.notes.count { it.severity == Severity.ERROR && it.text.startsWith("Cannot add") }
}

/** Knows which boards of [document] are as its schematic says, a moment after either changes. */
internal class InStep(private val document: DesignDocument) {
    /** What is known of the boards, by their files. Locked ones are not among them. */
    var steps: Map<String, BoardStep> by mutableStateOf(emptyMap())
        private set

    /** The titles that were on the notice when it was closed. */
    private var dismissed: Set<String> by mutableStateOf(emptySet())

    /** How many changes [board] waits for, or null until that is known. */
    fun countOf(board: ProjectBoard): Int? = steps[board.file]?.rows?.size

    /** What the status text says of the board in the view, or null where nothing is known. */
    val inWords: String?
        get() {
            val board = document.board ?: return null
            val count = countOf(board) ?: return null
            return when {
                count > 0 -> changesInWords(count) + " for the board"
                steps[board.file]?.update?.open.orEmpty().isNotEmpty() -> null
                document.project.head.boards.size > 1 -> "in step with the schematic"
                else -> null
            }
        }

    /** Keeps this as the design is. */
    @Composable
    fun KeptUp() {
        document.shelf.Kept()
        val project = document.project
        val libraries = document.shelf.all
        LaunchedEffect(project, libraries) {
            delay(PAUSE)
            look()
        }
    }

    /** Compares all boards with the schematic. Those that are as they were when this was asked last are not looked at again. */
    suspend fun look(): Map<String, BoardStep> {
        val project = document.project
        steps = withContext(Dispatchers.Default) {
            val source = document.toPlace.source() ?: return@withContext emptyMap()
            project.head.boards.filter { !it.isLocked }.associate { board ->
                ensureActive()
                board.file to stepOf(project, board, source)
            }
        }
        return steps
    }

    private fun stepOf(project: Project, board: ProjectBoard, source: NetlistSource): BoardStep {
        val content = project.readBoard(board)
        val scope = project.scopeOf(board)
        steps[board.file]?.takeIf { it.content === content && it.source === source && it.scope == scope }?.let { return it }
        return BoardStep(content, source, scope, project.updated(source, libraries(), MATCH, listOf(board)).getValue(board))
    }

    fun libraries(): FootprintLibraries {
        val footprints = document.shelf.all.footprints
        return FootprintLibraries { id: LibraryId -> footprints[id]?.let { Lookup.Found(it) } ?: Lookup.NoItem }
    }

    /** Opens the panel that matches the two. */
    fun open() {
        document.tools.putAway()
        document.tools.jobs.now = StepJob(document)
    }

    /** Tells once that the board in the view waits for changes. */
    @Composable
    fun Told(modifier: Modifier) {
        val rows = document.board?.let { steps[it.file] }?.rows.orEmpty()
        val titles = rows.mapTo(HashSet()) { it.title }
        val isNews = rows.isNotEmpty() && !dismissed.containsAll(titles)
        if (!isNews || document.tools.job != null || document.isAsking) return
        NoticeBar(
            changesInWords(rows.size),
            modifier,
            icon = RulesIcons.Update,
            actions = listOf(NoticeAction("Show changes") { open() }),
            onClose = { dismissed = titles },
        )
    }

    companion object {
        /** A board loses what the schematic doesn't have any more, where that is chosen. */
        val MATCH = BoardUpdateOptions(removesUnusedFootprints = true, overridesBoard = true)

        /** How long after an edit the boards are compared, so that work goes on undisturbed. */
        private const val PAUSE = 800L

        fun changesInWords(count: Int): String = "The schematic has ${many(count, "change")}"
    }
}
