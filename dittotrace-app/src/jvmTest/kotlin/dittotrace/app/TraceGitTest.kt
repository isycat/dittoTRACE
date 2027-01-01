package dittotrace.app

import com.isycat.ditto.github.ChangeKind
import com.isycat.ditto.github.LocalGit
import dittotrace.project.ProjectHead
import dittotrace.project.withChanged
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.files.systemFiles
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** With the git of this computer, in a repository of its own. */
class TraceGitTest {
    private val top: File = createTempDirectory("trace-git").toFile()
    private val window = OneWindow()
    private val git = TraceGit(LocalGit()).also { it.window = window }

    @AfterTest
    fun tidy() {
        top.deleteRecursively()
    }

    @Test
    fun aRenamedBoardIsToldAsOldAndNew() = runBlocking {
        val design = committed()
        val board = design.project.head.boards.single()
        design.change("Rename", design.project.withChanged(board.copy(name = "Main")))
        assertTrue(checkNotNull(git.front).dirty)
        git.save(checkNotNull(git.front))
        assertFalse(design.dirty)
        git.controller.syncNow()
        val change = checkNotNull(git.controller.snapshot).changes.single()
        assertEquals(ChangeKind.MODIFIED, change.kind)
        val project = assertNotNull(git.controller.projectOf(git.front))
        val item = git.itemOf(change.path, "hardware/", project, checkNotNull(git.front))
        assertEquals(design.title to "Project", item.name to item.about)
        val told = git.changes(change.path, at("HEAD:${change.path}"), File(top, change.path).readText())
        assertTrue(told.any { it.before == board.name && it.after == "Main" }, "$told")
    }

    @Test
    fun whatGitPutsBackIsReadAgain() = runBlocking {
        val design = committed()
        val board = design.project.head.boards.single()
        design.change("Rename", design.project.withChanged(board.copy(name = "Main")))
        git.save(checkNotNull(git.front))
        run("checkout", "--", ".")
        assertNull(git.reload(top.path))
        assertEquals(board.name, design.project.head.boards.single().name)
        assertEquals(board.name, design.board?.name)
        assertFalse(design.dirty || design.undo.canUndo)
        // What is saved next starts from what was read.
        design.change("Rename", design.project.withChanged(board.copy(name = "Second")))
        git.save(checkNotNull(git.front))
        assertEquals("Second", readDesign(systemFiles, design.file).head.boards.single().name)
    }

    @Test
    fun aProjectThatCannotBeReadStaysAsItIs() = runBlocking {
        val design = committed()
        val before = design.project
        File(top, "hardware/${ProjectHead.FILE}").writeText("<<<<<<< ours\n")
        assertNotNull(git.reload(top.path))
        assertEquals(before, design.project)
    }

    @Test
    fun aPressedFileIsShown() = runBlocking {
        val design = committed()
        val document = checkNotNull(git.front)
        git.controller.syncNow()
        val project = checkNotNull(git.controller.projectOf(document))
        design.side = DesignDocument.Side.SOLID
        val board = design.project.head.boards.single()
        assertTrue(git.select(document, git.itemOf("hardware/${board.file}", "hardware/", project, document)))
        assertEquals(DesignDocument.Side.BOARD, design.side)
        val sheet = checkNotNull(design.project.loadSchematic()).hierarchy.places.first()
        assertTrue(git.select(document, git.itemOf("hardware/${sheet.file}", "hardware/", project, document)))
        assertEquals(DesignDocument.Side.SCHEMATIC to sheet.path, design.side to design.sheets.path)
        assertFalse(git.select(document, git.itemOf("README.md", "hardware/", project, document)))
    }

    @Test
    fun onlyAProjectDirectoryInARepositoryHasThePanel() = runBlocking {
        val design = committed()
        git.controller.syncNow()
        // The panel looks for the repository by what was found before.
        assertEquals(1, git.panel(design).size)
        assertTrue(git.panelShown)
        git.panelShown = false
        assertFalse(git.panelShown)
        design.kept.letGo()
        assertTrue(design.dirty && design.untitled)
        assertEquals(0, git.panel(design).size)
        assertNull(git.front?.place)
    }

    /** A sample in `hardware/` of a repository, saved and committed. */
    private suspend fun committed(): DesignDocument {
        run("init", "-q")
        val design = Sample.entries.last().open(null)
        design.saveAt(FilePath.of(File(top, "hardware").path))
        window.design = design
        run("add", ".")
        run("commit", "-qm", "First")
        return design
    }

    private fun at(what: String): String = run("show", what)

    private fun run(vararg words: String): String {
        val own = listOf("git", "-c", "user.name=A", "-c", "user.email=a@example.com", "-c", "commit.gpgsign=false")
        val process = ProcessBuilder(own + words).directory(top).redirectErrorStream(true).start()
        val said = process.inputStream.readBytes().decodeToString()
        check(process.waitFor() == 0) { said }
        return said
    }

    private class OneWindow : GitWindow {
        var design: DesignDocument? = null
        override val designs get() = listOfNotNull(design)
        override val front get() = design
        override val files get() = systemFiles

        override fun tell(text: String) = Unit

        override fun open(file: FilePath) = error("Nothing is opened here")

        override fun forget(file: FilePath) = Unit

        override fun launch(work: suspend () -> Unit) = runBlocking { work() }
    }
}
