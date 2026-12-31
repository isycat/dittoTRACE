package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Mode
import com.isycat.compose.ditto.ModeSelector
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.ProjectHead
import toolkit.appshell.keys.KeyAction
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.ui.model.UndoStack

/** A design that is open: its [project], and which of its boards is shown. */
class DesignDocument(file: FilePath, project: Project, untitled: Boolean) : EditorDocument {
    override var file: FilePath by mutableStateOf(file)
        private set
    override var untitled: Boolean by mutableStateOf(untitled)
        private set

    var project: Project by mutableStateOf(project)
        private set
    private var saved by mutableStateOf(project)

    /** The board in the view, or null where the design has none. */
    var board: ProjectBoard? by mutableStateOf(project.head.boards.firstOrNull())
        private set

    /** Which side of the design is in the view. One without a board starts with its schematic. */
    internal var side: Side by mutableStateOf(if (board == null) Side.SCHEMATIC else Side.BOARD)

    internal val sight = BoardSight()
    internal val sheets = SheetSights()
    internal val boardPanels = PanelPlaces(listOf(LAYERS), emptyList(), emptySet())
    internal val sheetPanels = PanelPlaces(listOf(SHEETS, NETS), emptyList(), setOf(NETS))

    override val title: String get() = project.head.name
    override val dirty: Boolean get() = project !== saved
    override val undo: UndoStack = UndoStack()
    override val keyActions: List<KeyAction> = listOf(sight.turnOver)

    /** Null for a design in a directory, which is written file by file and not as one. */
    override fun snapshot(): DocumentSnapshot? = if (file.name == ProjectHead.FILE) null else OneFile(project)

    @Composable
    override fun Content(modifier: Modifier) {
        Box(modifier) {
            when (side) {
                Side.SCHEMATIC -> SchematicScreen(this@DesignDocument, Modifier)
                Side.BOARD -> BoardScreen(this@DesignDocument, Modifier)
            }
            val sides = listOf(Mode(Side.SCHEMATIC, "Schematic"), Mode(Side.BOARD, "Board"))
            ModeSelector(sides, side, { side = it }, Modifier.align(Alignment.TopCenter).padding(top = 10.dp))
        }
    }

    internal enum class Side { SCHEMATIC, BOARD }

    /** A design as one file. */
    private inner class OneFile(private val taken: Project) : DocumentSnapshot {
        override suspend fun write(files: FileStore, file: FilePath) = files.write(file, taken.toFile())

        override fun savedAs(file: FilePath) {
            this@DesignDocument.file = file
            untitled = false
            saved = taken
        }
    }
}

/** The panels, by the names their places are kept under. */
internal const val LAYERS = "layers"
internal const val SHEETS = "sheets"
internal const val NETS = "nets"
