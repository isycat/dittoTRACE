package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.Tone
import dittotrace.board.FileModel
import dittotrace.board.Footprint
import dittotrace.board.project.openBoard
import dittotrace.project.ImportedProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.ui.Notice

/** What did not come along when a project of KiCad was brought in. */
internal class LeftBehind(
    /** The 3D models of parts that were not found, by their paths, with how many parts have each. */
    val models: Map<String, Int>,
    /** Other files that the project names and that were not found. */
    val files: List<String>,
    /** What the files of KiCad say that a design has no place for, each with the file that says it. */
    val told: List<Pair<String, String>>,
    /** What lies beside the project without being a part of it. */
    val others: List<String>,
) {
    private val count: Int get() = models.size + files.size + told.size

    /** Tells the person, once, unless nothing is missing. */
    fun tell(design: DesignDocument) {
        design.leftBehind = null
        if (count == 0) return
        lateinit var notice: Notice
        val show = NoticeAction("Show them") {
            design.context?.putAway(notice)
            design.tools.putAway()
            design.tools.jobs.now = LeftBehindJob(design, this)
        }
        notice = Notice("${many(count, "thing")} did not come along from KiCad", inWords, Tone.Warning, actions = listOf(show))
        design.context?.tell(notice, design)
    }

    private val inWords: String
        get() = listOfNotNull(
            many(models.size, "3D model").takeIf { models.isNotEmpty() },
            many(files.size, "file").takeIf { files.isNotEmpty() },
            many(told.size, "note").takeIf { told.isNotEmpty() },
        ).joinToString()

    companion object {
        /** What is missing in the design that was [read], as far as [store] can tell. */
        suspend fun by(read: ImportedProject, store: FileStore): LeftBehind = withContext(Dispatchers.Default) {
            val all = read.project.head.boards.flatMap { read.project.openBoard(it, ComputerClock).board.all<Footprint>() }
                .flatMap { part -> part.models.filterIsInstance<FileModel>().map { it.path }.distinct() }
                .groupingBy { it }.eachCount()
            val models = all.filterKeys { !isThere(it, read, store) }
            LeftBehind(
                models,
                (read.missing + read.outside.filter { it !in all }).distinct(),
                read.notCarried.map { it.where to it.what },
                read.others,
            )
        }

        private suspend fun isThere(model: String, read: ImportedProject, store: FileStore): Boolean = when {
            // Those beside the project came along, or are told as missing by it.
            model.startsWith(PROJECT_DIRECTORY) ->
                model.removePrefix(PROJECT_DIRECTORY).trimStart('/', '\\').replace('\\', '/') in read.project.files

            '$' in model -> false
            else -> attempt { store.kind(FilePath.of(model)) == FileKind.FILE }.getOrDefault(false)
        }
    }
}

/** Shows what was [left] behind. */
internal class LeftBehindJob(private val document: DesignDocument, private val left: LeftBehind) : BoardJob {
    override val shown: OpenBoard? get() = null
    override val isOfDesign: Boolean get() = true
    override val isLong: Boolean get() = true
    override val status: List<String> get() = emptyList()

    override suspend fun work() = Unit

    override fun cancel() = document.tools.jobs.leave(this)

    @Composable
    override fun Panel() = OneOffPanel("Left behind", ::cancel, ::cancel, main = "Done", icon = ExportIcons.BringIn) {
        Kind("3D models not found", left.models.map { (path, count) -> path to many(count, "part") })
        Kind("Files not found", left.files.map { it to "" })
        Kind("Not in the design", left.told.map { (where, what) -> what to where })
        Kind("Beside the project, not part of it", left.others.map { it to "" })
    }

    @Composable
    private fun Kind(title: String, rows: List<Pair<String, String>>) {
        if (rows.isEmpty()) return
        Section(title) { ItemList(rows.map { (text, about) -> ListItem(text, nameIn(text), about = about, tip = text) }, null, {}) }
    }

    /** The last step of a path, and words as they are. */
    private fun nameIn(text: String): String = if (' ' in text.substringAfterLast('/')) text else text.trimEnd('/').substringAfterLast('/')
}
