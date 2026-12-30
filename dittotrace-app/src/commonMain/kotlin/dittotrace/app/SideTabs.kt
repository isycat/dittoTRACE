package dittotrace.app

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.Mode
import com.isycat.compose.ditto.ModeSelector
import dittotrace.app.DesignDocument.Side
import dittotrace.board.Board
import dittotrace.board.Zone
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.withChanged
import dittotrace.project.withoutBoard
import toolkit.ui.OverWindow
import kotlin.math.roundToInt

/** Goes between the schematic of [document] and its board, and between its boards where it has several. */
@Composable
internal fun SideTabs(document: DesignDocument) {
    val side = if (document.side == Side.SOLID) Side.BOARD else document.side
    val sides = listOf(Side.SCHEMATIC, Side.BOARD)
    val board = document.board
    if (document.project.head.boards.size < 2 || board == null) {
        return ModeSelector(sides.map { Mode(it, it.words) }, side, { document.side = it })
    }
    val warning = Ditto.colors.warning
    val removing = remember { mutableStateOf<ProjectBoard?>(null) }
    val naming = remember { mutableStateOf<ProjectBoard?>(null) }
    val modes = listOf(
        Mode(Side.SCHEMATIC, Side.SCHEMATIC.words),
        Mode(Side.BOARD, "${Side.BOARD.words}, ${board.name}") { boardList(document, warning, naming::value::set, removing::value::set) },
    )
    ModeSelector(modes, side, { document.side = it })
    naming.value?.let { board -> Naming(document, board) { naming.value = null } }
    removing.value?.let { gone -> Removing(document, gone) { removing.value = null } }
}

@Composable
private fun Removing(document: DesignDocument, gone: ProjectBoard, onClose: () -> Unit) = OverWindow {
    Dialog(
        "Remove the board ${gone.name}?",
        "Remove",
        {
            onClose()
            document.change("Remove the board ${gone.name}", document.project.withoutBoard(gone))
        },
        onClose,
        about = "Its parts stay on the schematic",
        deletes = true,
    )
}

/** The boards. What can be done to one is in the menu of its row. */
private fun boardList(
    document: DesignDocument,
    warning: Color,
    onRename: (ProjectBoard?) -> Unit,
    onRemove: (ProjectBoard?) -> Unit,
): List<MenuEntry> {
    val rows = document.project.head.boards.map { board ->
        document.rowOf(board, warning, { document.menuOf(board, onRename, onRemove) }) { document.show(board) }
    }
    return rows + MenuLine + addBoard(document)
}

/** What can be done to [board], in the view or not. */
internal fun DesignDocument.menuOf(
    board: ProjectBoard,
    onRename: (ProjectBoard?) -> Unit,
    onRemove: (ProjectBoard?) -> Unit,
): List<MenuEntry> = listOf(
    MenuItem("Rename", DittoIcons.Edit) { onRename(board) },
    MenuItem(
        if (board.isLocked) "Unlock" else "Lock as made",
        DittoIcons.Lock,
        enabled = board.isLocked || project.isFilled(board),
        why = "Open it first, so that its areas are filled",
    ) {
        val step = if (board.isLocked) "Unlock" else "Lock"
        change("$step the board ${board.name}", project.withChanged(board.copy(isLocked = !board.isLocked)))
    },
    MenuItem("Remove", DittoIcons.Delete, deletes = true) { onRemove(board) },
)

/** Whether the areas of [board] have their copper. Only the board in the view is filled, and one is not locked without. */
private fun Project.isFilled(board: ProjectBoard) =
    hasCopper(board) || readBoard(board).all<Zone>().none { it.rule == null && it.isOnCopper }

/** What is said against calling [board] by [name], or null where it can be. */
internal fun DesignDocument.nameProblem(name: String, board: ProjectBoard? = null): String? = "There is a board ${name.trim()}".takeIf {
    project.head.boards.any { it.file != board?.file && it.name.equals(name.trim(), ignoreCase = true) }
}

/** Calls [board] by another [name]. Its file stays where it is. */
internal fun DesignDocument.rename(board: ProjectBoard, name: String) {
    if (name.trim() != board.name) change("Rename the board ${board.name}", project.withChanged(board.copy(name = name.trim())))
}

@Composable
private fun Naming(document: DesignDocument, board: ProjectBoard, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(board.name) }
    val problem = document.nameProblem(draft, board)
    val canRename = draft.isNotBlank() && problem == null

    fun rename() {
        if (!canRename) return
        document.rename(board, draft)
        onClose()
    }
    OverWindow {
        Dialog("Rename the board", "Rename", { rename() }, onClose, enabled = canRename, why = problem ?: "The board needs a name") {
            NewName(draft, problem, { rename() }) { draft = it }
        }
    }
}

internal fun addBoard(document: DesignDocument) = MenuItem(BoardAddJob.TITLE, DittoIcons.Add) { document.addBoard() }

/** Opens the panel that adds a board of the same schematic. */
internal fun DesignDocument.addBoard() {
    tools.putAway()
    tools.jobs.now = BoardAddJob(this)
}

/** A [board] with its size, and whether it is as the schematic says. */
private fun DesignDocument.rowOf(board: ProjectBoard, warning: Color, menu: () -> List<MenuEntry>, onPress: () -> Unit): MenuItem {
    val changes = inStep.countOf(board)
    val isBehind = !board.isLocked && changes != null && changes > 0
    val state = when {
        board.isLocked -> "as made"
        changes == null -> null
        isBehind -> many(changes, "change")
        else -> "in step"
    }
    return MenuItem(
        board.name,
        icon = if (board.isLocked) {
            DittoIcons.Lock
        } else if (isBehind) {
            RulesIcons.Update
        } else {
            StepIcons.Board
        },
        iconColor = if (isBehind) warning else Color.Unspecified,
        checked = board.file == this.board?.file,
        detail = listOfNotNull(project.readBoard(board).sizeInWords, state).joinToString(", "),
        menu = menu,
        onClick = onPress,
    )
}

/** How large a board is and how many layers it has, as "60 × 42 mm, 2 layers". */
internal val Board.sizeInWords: String
    get() {
        val layers = "${layers.copperCount} layers"
        val edges = outlineBox ?: return "No outline yet, $layers"
        fun inWords(length: Number) = "${(length.toDouble() / TENTH).roundToInt() / PER_MM}".removeSuffix(".0")
        return "${inWords(edges.width)} \u00d7 ${inWords(edges.height)} mm, $layers"
    }

/** A tenth of a millimetre, in nanometres. */
private const val TENTH = 100_000
private const val PER_MM = 10.0
