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
import dittotrace.board.Footprint
import dittotrace.board.checks.FootprintLibraries
import dittotrace.board.editing.FootprintExchange
import dittotrace.board.sync.BoardScope
import dittotrace.board.sync.BoardUpdate
import dittotrace.board.sync.BoardUpdateOptions
import dittotrace.board.sync.ChangeId
import dittotrace.board.sync.Question
import dittotrace.board.sync.boardNetlist
import dittotrace.model.LibraryId
import dittotrace.model.Lookup
import dittotrace.model.Severity
import dittotrace.model.compareNatural
import dittotrace.netlist.NetlistPart
import dittotrace.netlist.NetlistSource
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.scopeOf
import dittotrace.project.updated
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * A [content] of a board and all that [update] would change to have it as the schematic of [source] says, even against what was changed on
 * the board. [asking] is the update that leaves what only a person can say, and what the board changed itself.
 */
internal class BoardStep(
    val content: Board,
    val source: NetlistSource,
    val scope: BoardScope,
    val update: BoardUpdate,
    val asking: BoardUpdate,
) {
    private val netlist by lazy { source.boardNetlist(scope) }

    /** The parts and the nets that the schematic has for the board. */
    val parts: List<NetlistPart> get() = netlist.parts
    val nets: List<String> by lazy { netlist.nets.map { it.name }.sortedWith(::compareNatural) }
    val words = StepWords(content, update)
    val rows: List<StepRow> get() = words.toBoard

    /** Whether it is known which of the two was changed. Nothing is done to a board or asked about it before it has matched once. */
    val isKnown: Boolean get() = content.taken.isKnown

    /** What can be done without asking. */
    val unasked: Set<ChangeId> by lazy {
        if (isKnown) asking.unasked(content.all<Footprint>().mapTo(HashSet()) { "${it.id}" }) else emptySet()
    }

    /** What a person has to say. */
    val questions: List<Question> get() = if (isKnown) asking.open else emptyList()

    /** What a notice tells of: all that is neither done by itself nor asked about, and no new parts, which wait to be placed. */
    val told: List<StepRow> by lazy {
        if (!isKnown) return@lazy rows
        val asked = questions.flatMapTo(HashSet()) { it.about }
        rows.filter { row -> row.ids.none { it.kind == ChangeId.Kind.ADD_PART || it in asked || it in unasked } }
    }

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

    /** What was done last without asking, so that the same is never done over and over. */
    private var done: Pair<NetlistSource, Map<String, Set<ChangeId>>>? = null

    /** How many changes [board] waits for, or null until that is known. */
    fun countOf(board: ProjectBoard): Int? = steps[board.file]?.told?.size

    /** What the status text says of the board in the view, or null where nothing is known. */
    val inWords: String?
        get() {
            val board = document.board ?: return null
            val count = countOf(board) ?: return null
            return when {
                count > 0 -> changesInWords(count) + " for the board"
                steps[board.file]?.questions.orEmpty().isNotEmpty() -> null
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
        val isAtRest = document.isAtRest
        LaunchedEffect(project, libraries, isAtRest) {
            delay(PAUSE)
            look()
            if (isAtRest) follow(project)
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

    /** Does to the boards of [project] what needs no question, as a part of the edit that it follows from. */
    suspend fun follow(project: Project) {
        if (!FOLLOWS_BY_ITSELF || document.project !== project || document.isLeftBehind) return
        val wanted = steps.mapValues { it.value.unasked }.filterValues { it.isNotEmpty() }
        val source = steps[wanted.keys.firstOrNull()]?.source ?: return
        if (done == source to wanted) return
        val said = project.head.boards.filter { it.file in wanted }.associateWith { Said() }
        val followed = withContext(Dispatchers.Default) { Follower(project, source, libraries()).followed(said) }
        if (document.project !== project) return
        done = source to wanted
        document.follow(followed)
    }

    private fun stepOf(project: Project, board: ProjectBoard, source: NetlistSource): BoardStep {
        val content = project.readBoard(board)
        val scope = project.scopeOf(board)
        steps[board.file]?.takeIf { it.content === content && it.source === source && it.scope == scope }?.let { return it }
        fun updated(options: BoardUpdateOptions) = project.updated(source, libraries(), options, listOf(board)).getValue(board)
        return BoardStep(content, source, scope, updated(MATCH), updated(ASK))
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
        val rows = document.board?.let { steps[it.file] }?.told.orEmpty()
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

        /** Leaves what a person has to say, and what was changed on the board. A part keeps its place with another footprint. */
        val ASK = BoardUpdateOptions(exchange = FootprintExchange(alignsPads = false, keepsFields = true))

        /** Whether boards take what loses nothing on them without anybody pressing anything. */
        const val FOLLOWS_BY_ITSELF = true

        /** How long after an edit the boards are compared, so that work goes on undisturbed. */
        private const val PAUSE = 800L

        fun changesInWords(count: Int): String = "The schematic has ${many(count, "change")}"
    }
}
