package dittotrace.app

import dittotrace.project.ProjectHead
import dittotrace.project.withNewBoard
import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.systemFiles
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
        files.write(place.resolve("cloned").resolve("README.md"), "Mine".encodeToByteArray())
        assertNull(saved("cloned").newDirectory)
        assertEquals("Mine", files.read(place.resolve("cloned").resolve("README.md")).decodeToString())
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

    private suspend fun saved(name: String): DesignDocument {
        if (!::place.isInitialized) place = files.temporaryDirectory("saving")
        val design = DesignType.untitled()
        val asked = NewDirectory(design)
        design.newDirectory = asked
        asked.moveTo(place.resolve(name).text)
        asked.save()
        assertNull(asked.problem)
        assertEquals(place.resolve(name).resolve(ProjectHead.FILE), design.file)
        return design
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
