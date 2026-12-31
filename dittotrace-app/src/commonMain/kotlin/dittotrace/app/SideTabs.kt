package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.FloatingContent
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.MenuPart
import com.isycat.compose.ditto.Mode
import com.isycat.compose.ditto.ModeSelector
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.floating
import com.isycat.compose.ditto.opensMenu
import com.isycat.compose.ditto.pressable
import dittotrace.app.DesignDocument.Side
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.drawing.box
import dittotrace.model.Layer
import dittotrace.project.ProjectBoard
import dittotrace.project.withChanged
import dittotrace.project.withoutBoard
import toolkit.ui.OverWindow
import kotlin.math.roundToInt
import dittotrace.geometry.Box as Extent

/** Goes between the schematic of [document] and its board, and between its boards where it has several. */
@Composable
internal fun SideTabs(document: DesignDocument) {
    val side = if (document.side == Side.SOLID) Side.BOARD else document.side
    val sides = listOf(Side.SCHEMATIC, Side.BOARD)
    val board = document.board
    if (document.project.head.boards.size < 2 || board == null) {
        return ModeSelector(sides.map { Mode(it, it.words) }, side, { document.side = it })
    }
    var isOpen by remember { mutableStateOf(false) }
    val removing = remember { mutableStateOf<ProjectBoard?>(null) }
    val naming = remember { mutableStateOf<ProjectBoard?>(null) }
    // The shared choice of modes has no menu in it, so this is drawn as that is.
    Row(Modifier.floating(Floating.Bar).height(BAR).padding(horizontal = 6.dp), Arrangement.spacedBy(2.dp)) {
        FloatingContent {
            Tab("Schematic", side == Side.SCHEMATIC, hasMenu = false) { document.side = Side.SCHEMATIC }
            Box {
                Tab("Board, ${board.name}", side == Side.BOARD, hasMenu = true) {
                    if (side == Side.BOARD) isOpen = true else document.side = Side.BOARD
                }
                if (isOpen) {
                    Menu({ isOpen = false }, least = LIST) {
                        boardList(document, naming::value::set, removing::value::set) {
                            isOpen =
                                false
                        }
                    }
                }
            }
        }
    }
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

@Composable
private fun Tab(word: String, isLit: Boolean, hasMenu: Boolean, onPress: () -> Unit) = Box(
    Modifier.fillMaxHeight().then(if (hasMenu) Modifier.opensMenu() else Modifier).pressable(
        RectangleShape,
        role = Role.Tab,
        onClick = onPress,
    ).padding(horizontal = 10.dp).width(IntrinsicSize.Max),
    Alignment.Center,
) {
    val ink = if (isLit) Ditto.colors.accentText else Ditto.colors.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(word, style = if (isLit) Ditto.type.label.copy(fontWeight = FontWeight.Bold) else Ditto.type.label, color = ink)
        if (hasMenu) Icon(DittoIcons.KeyboardArrowDown, null, size = 14.dp, tint = ink)
    }
    if (isLit) {
        val shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)
        Box(
            Modifier.align(
                Alignment.BottomCenter,
            ).fillMaxWidth().padding(horizontal = 2.dp).height(3.dp).background(Ditto.colors.primary, shape),
        )
    }
}

/** The boards, and what can be done to the one in the view. */
private fun boardList(
    document: DesignDocument,
    onRename: (ProjectBoard?) -> Unit,
    onRemove: (ProjectBoard?) -> Unit,
    onClose: () -> Unit,
): List<MenuEntry> {
    val rows = document.project.head.boards.map { board ->
        MenuPart {
            BoardRow(document, board) {
                onClose()
                document.show(board)
            }
        }
    }
    val shown = document.board ?: return rows
    return rows + MenuLine + listOf(
        MenuItem("Rename ${shown.name}", DittoIcons.Edit) { onRename(shown) },
        MenuItem(if (shown.isLocked) "Unlock ${shown.name}" else "Lock ${shown.name} as made", DittoIcons.Lock) {
            val step = if (shown.isLocked) "Unlock" else "Lock"
            document.change("$step the board ${shown.name}", document.project.withChanged(shown.copy(isLocked = !shown.isLocked)))
        },
        MenuItem("Remove ${shown.name}", DittoIcons.Delete, deletes = true) { onRemove(shown) },
        MenuLine,
        addBoard(document),
    )
}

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

/** A board with its size, and whether it is as the schematic says. */
@Composable
private fun BoardRow(document: DesignDocument, board: ProjectBoard, onPress: () -> Unit) {
    val isShown = board.file == document.board?.file
    val count = document.inStep.countOf(board)
    val content = remember(document.project, board) { document.project.readBoard(board) }
    val shape = RoundedCornerShape(4.dp)
    val ground = if (isShown) Modifier.background(Ditto.colors.primaryContainer, shape) else Modifier
    Row(
        Modifier.fillMaxWidth().then(ground).heightIn(min = 44.dp).pressable(shape, onClick = onPress).padding(horizontal = 12.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Icon(StepIcons.Board, null, size = 16.dp)
        Column(Modifier.weight(1f)) {
            Text(board.name)
            Text(content.sizeInWords, style = Ditto.type.caption, color = Ditto.quietInk)
        }
        val isBehind = !board.isLocked && count != null && count > 0
        val ink = if (isBehind) Ditto.colors.warning else Ditto.quietInk
        val state = when {
            board.isLocked -> "as made"
            count == null -> ""
            isBehind -> many(count, "change")
            else -> "in step"
        }
        Text(state, style = Ditto.type.small, color = ink)
        val mark = if (board.isLocked) {
            DittoIcons.Lock
        } else if (isBehind) {
            RulesIcons.Update
        } else {
            DittoIcons.Check
        }
        if (state.isNotEmpty()) Icon(mark, null, size = 14.dp, tint = ink)
    }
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
private val BAR = 34.dp
private val LIST = 320.dp
