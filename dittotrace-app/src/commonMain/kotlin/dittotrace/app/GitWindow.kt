package dittotrace.app

import com.isycat.ditto.github.GitHubPlace
import com.isycat.ditto.github.Repository
import com.isycat.ditto.github.ui.GitDocument
import com.isycat.editormodule.host.HostDocuments
import dittotrace.project.ProjectHead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.systemFiles
import toolkit.ui.Notice

/** What git needs of the window that the designs are open in. */
internal interface GitWindow {
    val designs: List<DesignDocument>

    /** The design in front, or null where something else is. */
    val front: DesignDocument?
    val files: FileStore

    fun tell(text: String)

    fun open(file: FilePath)

    /** Forgets that [file] was worked on. */
    fun forget(file: FilePath)

    /** Does [work] beside the interface, and tells the person where it fails. */
    fun launch(work: suspend () -> Unit)
}

internal class HostWindow(private val state: HostDocuments, private val scope: CoroutineScope) : GitWindow {
    override val designs get() = state.documents.filterIsInstance<DesignDocument>()
    override val front get() = state.front as? DesignDocument
    override val files get() = state.moduleContext.files

    override fun tell(text: String) {
        state.moduleContext.tell(Notice(text))
    }

    override fun open(file: FilePath) = state.open(file)

    override fun forget(file: FilePath) = state.recentKept.map { it.file }.filter { placeOf(it) == file }.forEach(state::forgetRecent)

    override fun launch(work: suspend () -> Unit) {
        scope.launch { attempt { work() }.onFailure { state.problem = it.message ?: it::class.simpleName } }
    }
}

/** Saves it at [place] past the window's own Save, which is told. */
internal suspend fun DesignDocument.saveAt(place: FilePath) {
    val snapshot = snapshot()
    withContext(Background) { snapshot.write(context?.files ?: systemFiles, place) }
    snapshot.savedAs(place)
    context?.saved(this)
}

/** A design as git sees it. */
internal data class GitDesign(val design: DesignDocument) : GitDocument {
    override val title get() = design.title
    override val dirty get() = design.dirty
    override val place get() = if (design.untitled) null else project ?: design.file.text
    override val project get() = design.file.takeIf { !design.untitled && isProjectPlace(it) }?.let(::headOf)
}

/** The place of the file that the project in [directory] starts from, as git's parts name places. */
internal fun headOf(directory: FilePath): String {
    val place = onGitHub(directory) ?: return directory.resolve(ProjectHead.FILE).text
    return GitHubPlace(place.name, place.directoryPath() + ProjectHead.FILE).toString()
}

/** The directory of the project that starts from the file at [place]. */
internal fun directoryAt(place: String): FilePath = checkNotNull(FilePath.of(place).parent) { "$place is in no directory" }

/** Where on GitHub the project directory at [file] is, or null for one on this computer. */
internal fun onGitHub(file: FilePath): GitHubPlace? = GitHubPlace.of(file.text)

/** This place as a directory: empty for the top of the repository, and else ending in `/`. */
internal fun GitHubPlace.directoryPath(): String = path.trim('/').let { if (it.isEmpty()) "" else "$it/" }

/** The working copy of a repository on GitHub, as the files of projects are read from it and written to it. */
internal class RepositoryCopy(private val repository: Repository) : RepositoryFiles {
    override val paths: Set<String> get() = repository.copy.paths.toSet()

    override suspend fun read(paths: Set<String>): Map<String, ByteArray> =
        paths.mapNotNull { path -> repository.content(path)?.let { path to it } }.toMap()

    override suspend fun write(files: Map<String, ByteArray?>) = repository.writeContents(files)
}
