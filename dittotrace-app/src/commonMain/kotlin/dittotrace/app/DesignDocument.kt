package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

    internal val sight = BoardSight()

    override val title: String get() = project.head.name
    override val dirty: Boolean get() = project !== saved
    override val undo: UndoStack = UndoStack()
    override val keyActions: List<KeyAction> = listOf(sight.turnOver)

    /** Null for a design in a directory, which is written file by file and not as one. */
    override fun snapshot(): DocumentSnapshot? = if (file.name == ProjectHead.FILE) null else OneFile(project)

    @Composable
    override fun Content(modifier: Modifier) = BoardScreen(this, modifier)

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
