package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.PanelSpec
import com.isycat.ditto.github.GitBackend
import com.isycat.ditto.github.GitHub
import com.isycat.ditto.github.GitHubPlace
import com.isycat.ditto.github.Repository
import com.isycat.ditto.github.ui.GIT_PANEL_TITLE
import com.isycat.ditto.github.ui.GitController
import com.isycat.ditto.github.ui.GitDocument
import com.isycat.ditto.github.ui.GitHubAction
import com.isycat.ditto.github.ui.GitItem
import com.isycat.ditto.github.ui.GitLayer
import com.isycat.ditto.github.ui.GitPanelContent
import com.isycat.ditto.github.ui.GitPanelIcon
import com.isycat.ditto.github.ui.GitPanelMark
import com.isycat.ditto.github.ui.GitProgram
import com.isycat.ditto.github.ui.GitProject
import com.isycat.ditto.github.ui.GitSaveFailed
import com.isycat.ditto.github.ui.GitValueChange
import com.isycat.editormodule.host.HostDocuments
import dittotrace.project.ProjectHead
import kotlinx.coroutines.withContext
import toolkit.text.loc
import toolkit.ui.MenuItem

/** dittoTRACE as the shared git panel sees it: its designs that are project directories, and what their files and changes are called. */
internal class TraceGit(local: GitBackend?, gitHub: GitHub? = null) : GitProgram {
    /** The window with the designs, or null before it is there. */
    var window: GitWindow? by mutableStateOf(null)
    val controller = GitController(this, local, gitHub)

    /** Gets the files of the repository of a name on GitHub, or null where it was let go of. */
    private val repositories: suspend (String) -> RepositoryFiles? = { name -> gitHub?.repository(name)?.let(::RepositoryCopy) }

    override val name = "dittoTRACE"
    override val documents: List<GitDocument> get() = window?.designs.orEmpty().map(::GitDesign)
    override val front: GitDocument? get() = window?.front?.let(::GitDesign)

    override suspend fun save(document: GitDocument) {
        val design = document.design
        attempt { design.saveAt(design.file) }.onFailure { throw GitSaveFailed(it.message ?: "${it::class.simpleName}", it) }
    }

    override suspend fun reload(repoRoot: String): String? {
        val top = repoRoot.replace('\\', '/').trimEnd('/')
        var problem: String? = null
        for (design in window?.designs.orEmpty()) {
            val head = GitDesign(design).project?.replace('\\', '/') ?: continue
            if (!head.startsWith("$top/", ignoreCase = true)) continue
            attempt {
                val files = checkNotNull(window).files
                design.kept.replaceBy(withContext(Background) { readDesign(files, design.file).withLabelsRead() })
            }.onFailure { problem = "${design.title}: ${it.message ?: it::class.simpleName}" }
        }
        return problem
    }

    override fun tell(text: String) {
        window?.tell(text)
    }

    override var panelShown: Boolean
        get() = window?.front?.panelsShown?.let { !it.hidden && !it.folded(GIT) } ?: false
        set(value) {
            window?.front?.panelsShown?.run {
                if (value) hidden = false
                fold(GIT, !value)
            }
        }

    override fun itemOf(path: String, within: String, project: GitProject, document: GitDocument): GitItem {
        val item = fileItem(path, within, document.design.project, document.title)
        return GitItem(item.name, item.about, item.icon, item.shows)
    }

    override suspend fun changes(path: String, before: String?, after: String?): List<GitValueChange> =
        withContext(Background) { fileChanges(path, before, after) }.map { GitValueChange(it.name, it.before, it.after) }

    override fun select(document: GitDocument, item: GitItem): Boolean =
        document.design.bringUp(item.what as? FileItem.Shown ?: return false)

    override val projectFile = ProjectHead.FILE

    override suspend fun projectsIn(repository: Repository): List<String> = RepositoryCopy(repository).projects()

    override fun projectTitle(place: String): String = dittotrace.app.projectTitle(place)

    override fun open(place: String) {
        window?.open(directoryAt(place))
    }

    override val canSave: Boolean get() = window?.front != null

    override fun saveAt(document: GitDocument, place: String) {
        window?.launch {
            document.design.saveAt(directoryAt(place))
            controller.onProjectSaved(place)
        }
    }

    override fun letGo(document: GitDocument) {
        val file = document.design.file
        document.design.kept.letGo()
        window?.forget(file)
    }

    override fun fileName(text: String): String = text.filterNot { it in NOT_IN_NAMES || it.isISOControl() }.trim().trimEnd('.')

    /** The files of the repository that the directory at [place] is in, or null where it is on this computer. */
    internal suspend fun filesOf(place: GitHubPlace): RepositoryFiles =
        checkNotNull(repositories(place.name)) { "${place.name} is not connected" }

    /** Its work and its questions, once in the window of [state]. */
    @Composable
    fun Layer(state: HostDocuments) {
        val scope = rememberCoroutineScope()
        val here = remember(state) { HostWindow(state, scope).also { window = it } }
        GitLayer(controller)
        for (design in here.designs) {
            key(design) {
                LaunchedEffect(design.timesSaved) {
                    if (design.timesSaved > 0) GitDesign(design).project?.let(controller::onProjectSaved)
                }
            }
        }
    }

    /** The panel over the views of [design], where that is a project in a repository. */
    fun panel(design: DesignDocument): List<PanelSpec> {
        val document = GitDesign(design)
        if (controller.projectOf(document) == null) return emptyList()
        val sign: @Composable () -> Unit = { GitPanelMark(controller) }
        return listOf(
            PanelSpec(GIT, GIT_PANEL_TITLE.loc, icon = GitPanelIcon, actions = { sign() }, scrolls = false) {
                GitPanelContent(controller, document)
            },
        )
    }

    /** [action] in a menu, where it can be done now. */
    fun entry(action: GitHubAction): MenuItem? =
        MenuItem(action.title.loc, icon = action.icon) { action.run(controller) }.takeIf { action.available(controller) }

    private val GitDocument.design get() = (this as GitDesign).design

    private companion object {
        /** What the file names of some system can't have. */
        const val NOT_IN_NAMES = "<>:\"/\\|?*"
    }
}

/** Git on this computer, or null where there is none, as in a browser. */
internal expect fun gitHere(): GitBackend?

/** Has [shown] in the view, where this design has it. */
private fun DesignDocument.bringUp(shown: FileItem.Shown): Boolean = when (shown) {
    is FileItem.Shown.Board -> project.head.board(shown.file)?.let {
        show(it)
        side = DesignDocument.Side.BOARD
    } != null

    is FileItem.Shown.Sheet -> project.loadSchematic()?.hierarchy?.places?.find { it.file == shown.file }?.let {
        sheets.path = it.path
        side = DesignDocument.Side.SCHEMATIC
    } != null
}
