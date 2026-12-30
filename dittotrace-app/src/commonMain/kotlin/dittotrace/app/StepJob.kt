package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.edited
import dittotrace.board.sync.ChangeId.Kind
import dittotrace.board.sync.SchematicUpdateOptions
import dittotrace.board.sync.changes
import dittotrace.board.sync.updatedFrom
import dittotrace.board.view.BoardView
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.updated
import dittotrace.project.withBoards
import dittotrace.project.withMatched
import dittotrace.project.withSchematic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/** Has the boards of [document] follow its schematic, or its schematic follow one of them, change by change. */
internal class StepJob(private val document: DesignDocument) : BoardJob {
    /** What a design becomes by what is ticked, which are the wishes it is [of], and the board in the view then. */
    private class Made(val of: Wishes, val project: Project, val shown: OpenBoard?)

    /** All that has to be made again when it changes. */
    private data class Wishes(val isToBoards: Boolean, val ticked: Set<String>, val off: Set<String>)

    private val project = document.project
    private var wishes by mutableStateOf(Wishes(isToBoards = true, ticked = emptySet(), off = emptySet()))
    private var steps: Map<String, BoardStep>? by mutableStateOf(null)
    private var made: Made? by mutableStateOf(null)

    /** What the schematic can take from the board that is ticked. */
    private var back: List<StepRow> by mutableStateOf(emptyList())

    val boards: List<ProjectBoard> = project.head.boards
    val hasSeveral: Boolean get() = boards.size > 1
    val isToBoards: Boolean get() = wishes.isToBoards
    val isReady: Boolean get() = steps != null
    val canApply: Boolean get() = made?.of == wishes && rows.any(::isOn)

    /** What is done, each once however many of the boards it is done to. */
    val rows: List<StepRow> get() = if (isToBoards) tickedSteps.flatMap { it.rows }.distinctBy { it.title } else back

    /** The parts that can't be added, as no library has their footprints. */
    val missing: Int get() = if (isToBoards) tickedSteps.maxOfOrNull { it.missing } ?: 0 else 0

    private val tickedSteps get() = boards.filter { it.file in wishes.ticked }.mapNotNull { steps?.get(it.file) }

    override val isOfDesign: Boolean get() = true
    override val shown: OpenBoard? get() = made?.shown

    override val status: List<String>
        get() {
            val behind = steps.orEmpty().values.filter { it.rows.isNotEmpty() }
            return listOf(
                when {
                    steps == null -> "Comparing schematic and board"
                    behind.isEmpty() -> "In step with the schematic"
                    hasSeveral -> "${many(behind.size, "board")} ${if (behind.size == 1) "is" else "are"} behind the schematic"
                    else -> InStep.changesInWords(behind.single().rows.size) + " for the board"
                },
            )
        }

    /** What the button says that makes the changes. */
    val main: String
        get() = when {
            !isToBoards -> "Change the schematic"
            hasSeveral -> "Change ${many(tickedSteps.count { step -> step.rows.any(::isOn) }, "board")}"
            else -> "Make ${many(rows.count(::isOn), "change")}"
        }

    /** What stands under the name of [board]. */
    fun about(board: ProjectBoard): String = when {
        board.isLocked -> "Locked, stays as made"
        else -> when (val count = steps?.get(board.file)?.rows?.size) {
            null -> ""
            0 -> "In step"
            else -> many(count, "change")
        }
    }

    fun isTicked(board: ProjectBoard): Boolean = board.file in wishes.ticked

    /** The schematic can only follow one board, so another ticked one takes its place. */
    fun tick(board: ProjectBoard, on: Boolean) {
        val others = if (isToBoards) wishes.ticked else emptySet()
        wishes = wishes.copy(ticked = if (on) others + board.file else others - board.file)
    }

    fun turn(isToBoards: Boolean) {
        val one = listOfNotNull(document.board?.takeIf { !it.isLocked }?.file).toSet()
        wishes = if (isToBoards) toBoardsAtFirst(steps.orEmpty()) else Wishes(isToBoards = false, one, emptySet())
    }

    fun isOn(row: StepRow): Boolean = row.title !in wishes.off

    fun turn(row: StepRow, on: Boolean) {
        wishes = wishes.copy(off = if (on) wishes.off - row.title else wishes.off + row.title)
    }

    /** Every board that is behind follows, but nothing is taken off one unasked, and no nets become one. */
    private fun toBoardsAtFirst(steps: Map<String, BoardStep>): Wishes {
        val off = steps.values.flatMap { it.rows }.filter { it.takesOff || it.joins }.mapTo(HashSet()) { it.title }
        return Wishes(isToBoards = true, steps.filterValues { it.rows.isNotEmpty() }.keys, off)
    }

    override suspend fun work() {
        val known = document.inStep.look()
        wishes = toBoardsAtFirst(known)
        steps = known
        snapshotFlow { wishes }.collectLatest { wishes ->
            if (wishes.isToBoards) {
                made = withContext(Dispatchers.Default) { toBoards(wishes) }
            } else {
                val (rows, after) = withContext(Dispatchers.Default) { toSchematic(wishes) }
                back = rows
                made = after
            }
        }
    }

    private fun toBoards(wishes: Wishes): Made? {
        val chosen = boards.filter { it.file in wishes.ticked }
        val known = steps.orEmpty()
        val source = chosen.firstNotNullOfOrNull { known[it.file]?.source } ?: return null
        val left = chosen.associate { board ->
            board.file to known[board.file]?.rows.orEmpty().filter { it.title in wishes.off }.flatMapTo(HashSet()) { it.ids }
        }
        val updates = project.updated(source, document.inStep.libraries(), InStep.MATCH, chosen) { board, id ->
            id !in
                left.getValue(board.file)
        }
        val open = document.openBoard
        var shown: OpenBoard? = null
        val contents = updates.mapValues { (board, update) ->
            val added = update.added.mapNotNull(update.board.handles::get)
            if (added.isEmpty()) {
                if (open?.board?.file == board.file) shown = open.with(open.rules.after(update.board))
                return@mapValues update.board
            }
            // They all come at one place under the board. That is their first row's.
            val rules = (open?.takeIf { it.board.file == board.file } ?: OpenBoard.of(project, board)).rules.after(update.board)
            val placed = update.board.under(added, rules.facts.view.let { view -> { handle -> view.boxOf(handle) } })
            if (open?.board?.file == board.file) shown = open.with(rules.after(placed))
            placed
        }
        return Made(wishes, project.withBoards(contents, filled = false), shown)
    }

    private fun toSchematic(wishes: Wishes): Pair<List<StepRow>, Made?> {
        val step = wishes.ticked.singleOrNull()?.let { steps.orEmpty()[it] } ?: return emptyList<StepRow>() to null
        val options = SchematicUpdateOptions(updatesFields = true, updatesNets = true, scope = step.scope)
        val rows = step.words.toSchematic(step.source.updatedFrom(step.content, options).notes.changes())
        val left = rows.filter { it.title in wishes.off }.flatMapTo(HashSet()) { it.ids }
        val after = step.source.updatedFrom(step.content, options) { it !in left }
        val followed = project.withSchematic(after.schematic)
        // What the schematic has taken is no longer the board's alone.
        return rows to Made(wishes, followed.withMatched(sourceOf(after.schematic), boards.filter { it.file in wishes.ticked }), null)
    }

    fun apply() {
        made?.takeIf {
            it.of == wishes
        }?.let { document.change("Match schematic and ${if (hasSeveral) "boards" else "board"}", it.project) }
        val asks = isToBoards
        cancel()
        if (asks) document.footprintQuestion.ask(document.toPlace.lacking())
    }

    override fun cancel() = document.tools.jobs.leave(this)

    /** Shows the place of a change on the board. */
    fun lookAt(at: Point) {
        if (document.side == DesignDocument.Side.BOARD) document.sight.lookAt(at)
    }

    /** What stands beside each change that is made to the board in the view, and whether it is ticked. */
    fun labels(): List<Triple<Point, String, Boolean>> {
        val step = document.board?.file?.takeIf { it in wishes.ticked }?.let { steps?.get(it) } ?: return emptyList()
        if (!isToBoards) return emptyList()
        return step.rows.mapNotNull { row -> (row.at ?: placeOf(row))?.let { Triple(it, row.label, isOn(row)) } }
    }

    /** Where the parts came that [row] adds, which is under the board. */
    private fun placeOf(row: StepRow): Point? {
        val open = shown?.takeIf { row.isNew } ?: return null
        val paths = row.ids.filter { it.kind == Kind.ADD_PART }.mapTo(HashSet()) { it.of }
        var box = Box.EMPTY
        open.view.board.items.forEach { handle, item ->
            if (item is Footprint && "${item.origin.path}" in paths) box = box.merged(open.view.boxOf(handle))
        }
        return if (box == Box.EMPTY) null else Point(box.center.x, box.bottom + UNDER)
    }

    @Composable
    override fun Panel() = StepPanel(this)

    private companion object {
        const val UNDER = 1_500_000
    }
}

internal fun BoardView.boxOf(handle: Int): Box = this[ItemKey(handle)]?.box ?: Box.EMPTY

/** This with the new [parts] in rows, all of them under what else is on it. */
internal fun Board.under(parts: List<Int>, boxOf: (Int) -> Box): Board {
    val at = (items.find(parts.first()) as Footprint).at
    val rows = inRows(parts, at, boxOf)

    // The rows stand around the place, and are to begin there.
    fun Board.placeOf(part: Int) = (items.find(part) as Footprint).at.y
    val top = parts.minOf { part -> rows.placeOf(part) + boxOf(part).top - placeOf(part) }
    val down = Point(0, at.y - top)
    return rows.edited {
        for (part in parts) {
            set(
                part,
                (get(part) as Footprint).let {
                    it.copy(
                        transform = it.transform.copy(
                            offset =
                            it.at + down,
                        ),
                    )
                },
            )
        }
    }
}
