package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.editormodule.host.systemHost
import dittotrace.project.Project
import dittotrace.project.ProjectDirectory
import dittotrace.project.ProjectHead
import dittotrace.project.canTakeProject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.shown
import toolkit.files.systemFiles

/** Turns [design] into a project directory. The file it came from stays as it is. */
internal class NewDirectory(val design: DesignDocument) {
    private val files: FileStore get() = design.context?.files ?: systemFiles

    /** The directory it becomes, as typed. */
    var path: String by mutableStateOf(startOf(design).shown)
        private set

    /** Why it can't be saved there, or null where nothing is known to be in the way. */
    var problem: String? by mutableStateOf(null)
        private set

    var isSaving: Boolean by mutableStateOf(false)
        private set

    val directory: FilePath? get() = path.trim().takeIf { it.isNotEmpty() }?.let(FilePath::of)

    /** What the directory will hold, and what each is. */
    val contents: List<Content> = contentsOf(design.project)

    class Content(val name: String, val about: String, val isDirectory: Boolean = false, val depth: Int = 1)

    fun moveTo(typed: String) {
        path = typed
        problem = null
    }

    /** Puts it in [parent], under the name it has. */
    fun moveInto(parent: FilePath) = moveTo(parent.resolve(directory?.name ?: design.title).shown)

    /** Looks whether something is there already. */
    suspend fun check() {
        val directory = directory ?: return
        val found = attempt { whyNot(directory) }.getOrElse { it.message ?: "It can't be read" }
        if (directory == this.directory) problem = found
    }

    /** Saves it there. Nothing that is there is replaced. */
    suspend fun save() {
        val directory = directory ?: return
        if (isSaving) return
        isSaving = true
        try {
            check()
            if (problem ==
                null
            ) {
                attempt { saveIn(directory) }.onFailure { problem = "It could not be saved: ${it.message ?: it::class.simpleName}" }
            }
        } finally {
            isSaving = false
        }
    }

    private suspend fun saveIn(directory: FilePath) {
        val snapshot = design.snapshot()
        val head = directory.resolve(ProjectHead.FILE)
        withContext(Dispatchers.Default) { snapshot.write(files, head) }
        snapshot.savedAs(head)
        design.newDirectory = null
        // It is open already, so this only has the program remember where it is now.
        design.context?.open(head)
    }

    /** What [work] gives or how it failed, whatever a platform's files throw. */
    private suspend fun <T> attempt(work: suspend () -> T): Result<T> =
        runCatching { work() }.onFailure { if (it is CancellationException) throw it }

    private suspend fun whyNot(directory: FilePath): String? = when (files.kind(directory)) {
        null -> null
        FileKind.DIRECTORY -> "There’s already a directory called ${directory.name}".takeUnless {
            canTakeProject(NamesIn(namesIn(directory)))
        }
        else -> "There’s already a file called ${directory.name}"
    }

    private suspend fun namesIn(directory: FilePath) =
        files.entries(directory).map { if (it.kind == FileKind.DIRECTORY) "${it.path.name}/" else it.path.name }

    /** A directory of which only the names in it matter. */
    private class NamesIn(private val names: List<String>) : ProjectDirectory {
        override fun read(path: String): ByteArray? = null

        override fun list(path: String): List<String> = names
    }

    companion object {
        /** Beside its file, or among the documents of the person where it was never saved. */
        private fun startOf(design: DesignDocument): FilePath {
            val parent = design.file.parent?.takeUnless { design.untitled && it.parent == null }
            return (parent ?: systemHost.documentsDirectory()).resolve(design.title)
        }

        internal fun contentsOf(project: Project): List<Content> {
            val names = project.toDirectory().keys.filterNot { it.substringAfterLast('/').startsWith('.') || it.startsWith('.') }
            val boards = project.head.boards.associateBy { it.file }
            val result = mutableListOf(Content(ProjectHead.FILE, "the boards"))
            for ((folder, inside) in (names - ProjectHead.FILE).groupBy { it.substringBefore('/', "") }.entries.sortedBy { it.key }) {
                if (folder.isNotEmpty()) {
                    // Only sheets and boards are told one by one.
                    val isListed = folder == "schematic" || folder == "boards"
                    val about = counted(inside.size, if (folder == "parts") "part" else "file")
                    result += Content(folder, if (isListed) "" else about, isDirectory = true)
                    if (!isListed) continue
                }
                inside.sorted().mapTo(result) { file ->
                    Content(
                        file.removePrefix("$folder/"),
                        aboutOf(file, folder, boards[file]?.name),
                        depth = if (folder.isEmpty()) 1 else 2,
                    )
                }
            }
            return result
        }

        private fun aboutOf(file: String, folder: String, board: String?): String = when {
            board != null -> board
            folder == "schematic" -> "sheet"
            file.endsWith(".fill") -> "its copper"
            else -> ""
        }

        private fun counted(count: Int, name: String) = if (count == 1) "1 $name" else "$count ${name}s"
    }
}
