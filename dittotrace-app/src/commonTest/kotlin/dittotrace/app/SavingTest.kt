package dittotrace.app

import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import dittotrace.project.ProjectHead
import dittotrace.project.withNewBoard
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import toolkit.files.systemFiles
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SavingTest {
    private val files: FileStore = systemFiles
    private lateinit var place: FilePath

    @Test
    fun aDesignBecomesAProjectDirectoryAndIsSavedThereFromThenOn() = runTest {
        val design = saved("small")
        assertEquals("small", design.title)
        assertFalse(design.untitled || design.dirty)

        design.change("Start the board", design.project.withNewBoard("Board"))
        assertTrue(design.dirty)
        val head = design.file
        val snapshot = design.snapshot()
        snapshot.write(files, head)
        snapshot.savedAs(head)
        assertFalse(design.dirty)
        assertEquals(listOf("Board"), readDesign(files, head).head.boards.map { it.name })

        design.undo.undo()
        design.snapshot().write(files, head)
        assertTrue(readDesign(files, head).head.boards.isEmpty())
    }

    @Test
    fun aProjectIsReadByOthersOnlyAsASaveLeftIt() = runTest {
        val design = saved("small")
        assertNotNull(readSavedProject(files, design.file))
        design.change("Start the board", design.project.withNewBoard("Board"))
        // The disk is full as the project's own file is written, after the board.
        val full = object : FileStore by files {
            override suspend fun write(file: FilePath, bytes: ByteArray) =
                if (file.name == ProjectHead.FILE) throw FileProblem("The disk is full") else files.write(file, bytes)
        }
        assertFailsWith<FileProblem> { design.snapshot().write(full, design.file) }
        assertNull(readSavedProject(files, design.file))

        design.undo.undo()
        design.snapshot().write(files, design.file)
        val read = assertNotNull(readSavedProject(files, design.file)).project
        assertEquals(design.project.toDirectory().keys, read.toDirectory().keys.filterNot { it == ".cache/.gitignore" }.toSet())
    }

    @Test
    fun theHostHearsOfADesignThatBecameAProject() = runTest {
        val told = Told()
        val design = saved("small", told)
        assertEquals(listOf<EditorDocument>(design), told.saved)
        val again = NewDirectory(design, told)
        again.moveTo(design.file.text)
        again.save()
        assertNotNull(again.problem)
        assertEquals(1, told.saved.size, "Nothing was saved")
    }

    @Test
    fun nothingThatIsThereIsReplaced() = runTest {
        saved("small")
        val second = NewDirectory(DesignType.untitled())
        second.moveTo(place.resolve("small").text)
        second.save()
        assertEquals("There’s already a directory called small", second.problem)
        assertTrue(second.design.untitled)
        second.moveTo(place.resolve("other").text)
        assertNull(second.problem)
    }

    @Test
    fun aFreshRepositoryTakesAProject() = runTest {
        place = files.temporaryDirectory("saving")
        val mine = listOf("README.md", "LICENSE", ".gitignore", ".gitattributes", ".git/config")
        val cloned = place.resolve("cloned")

        fun at(name: String) = name.split('/').fold(cloned, FilePath::resolve)
        for (name in mine) files.write(at(name), "Mine".encodeToByteArray())
        val design = saved("cloned")
        assertNull(design.newDirectory)
        design.change("Start the board", design.project.withNewBoard("Board"))
        design.snapshot().write(files, design.file)
        for (name in mine) assertEquals("Mine", files.read(at(name)).decodeToString(), name)
    }

    @Test
    fun aProjectIsKnownByTheFileThatItStartsFrom() = runTest {
        val design = saved("small")
        val head = design.file.resolve(ProjectHead.FILE)
        assertEquals(design.file, projectOf(files, head))
        assertTrue(holdsDesign(files, design.file))
        assertFalse(holdsDesign(files, place))
        // One file by that name would leave the project without its beginning.
        assertFailsWith<FileProblem> { design.snapshot().write(files, head) }
        val alone = place.resolve(ProjectHead.FILE)
        design.snapshot().write(files, alone)
        assertNull(projectOf(files, alone))
        assertNotNull(readDesign(files, alone))
    }

    @Test
    fun whatIsWantedIsOfferedFirst() {
        val wish = SaveWish()
        assertEquals(listOf("One file", "Project directory (for git)"), wish.types.map { it.name })
        wish.choose(SaveKind.PROJECT)
        assertTrue(wish.types.first().directory && wish.types.size == 2)
    }

    @Test
    fun oneFileHoldsAllOfADirectory() = runTest {
        val design = saved("small")
        val file = place.resolve("copy.$DESIGN_ENDING")
        val snapshot = design.snapshot()
        snapshot.write(files, file)
        snapshot.savedAs(file)
        assertEquals("copy", design.title)
        assertNotNull(readDesign(files, file))
    }

    private suspend fun saved(name: String, context: DocumentContext? = null): DesignDocument {
        if (!::place.isInitialized) place = files.temporaryDirectory("saving")
        val design = DesignType.untitled()
        val asked = NewDirectory(design, context)
        design.newDirectory = asked
        asked.moveTo(place.resolve(name).text)
        asked.save()
        assertNull(asked.problem)
        assertEquals(place.resolve(name), design.file)
        return design
    }

    /** Keeps which documents it was told are saved. */
    private class Told : DocumentContext {
        val saved = mutableListOf<EditorDocument>()

        override val log get() = error("Not asked for")
        override val scope get() = error("Not asked for")

        override fun <T : Any> shared(type: KClass<T>, make: () -> T): T = make()

        override fun show(document: EditorDocument) = Unit

        override fun close(document: EditorDocument) = Unit

        override fun saved(document: EditorDocument) {
            saved += document
        }
    }

    @AfterTest
    fun clean() = runTest { if (::place.isInitialized) remove(place) }

    private suspend fun remove(directory: FilePath) {
        for (entry in files.entries(directory)) {
            if (entry.kind == toolkit.files.FileKind.DIRECTORY) remove(entry.path) else files.delete(entry.path)
        }
        files.delete(directory)
    }
}
