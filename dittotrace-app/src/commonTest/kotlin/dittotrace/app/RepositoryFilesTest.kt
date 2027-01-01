package dittotrace.app

import dittotrace.project.Project
import dittotrace.project.ProjectHead
import dittotrace.project.withChanged
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RepositoryFilesTest {
    private val repository = InMemory()
    private val design = Sample.entries.last().open(null).project

    @Test
    fun aProjectIsReadAsItWasSaved() = runTest {
        for (directory in listOf("", "hardware/main/")) {
            repository.writeProject(directory, design, null)
            val read = repository.readProject(directory)
            val files = design.toDirectory().filterKeys { !isGenerated(it) }
            assertEquals(files.keys, read.toDirectory().keys)
            for ((path, content) in files) assertContentEquals(content, read.toDirectory()[path], path)
            assertNotNull(read.loadSchematic())
        }
    }

    @Test
    fun onlyWhatTheProjectNamesIsRead() = runTest {
        repository.writeProject("", design, null)
        repository.held["firmware/main.c"] = "int main".encodeToByteArray()
        repository.held["README.md"] = "Mine".encodeToByteArray()
        repository.readProject("")
        assertTrue(repository.asked.none { it.startsWith("firmware") || it == "README.md" })
        assertEquals(repository.asked.toSet().size, repository.asked.size, "Nothing is read twice")
        assertTrue(repository.rounds <= MOST_ROUNDS, "${repository.rounds}")
    }

    @Test
    fun onlyWhatChangedIsWritten() = runTest {
        repository.writeProject("a/", design, null)
        repository.written.clear()
        val board = design.head.boards.single()
        repository.writeProject("a/", design.withChanged(board.copy(name = "Main")), design)
        assertEquals(listOf("a/${ProjectHead.FILE}"), repository.written)
        assertEquals("Main", repository.readProject("a/").head.boards.single().name)
        repository.written.clear()
        repository.writeProject("a/", design, design)
        assertTrue(repository.written.isEmpty())
    }

    @Test
    fun filledCopperStaysOutOfTheRepository() = runTest {
        val board = design.head.boards.single()
        assertTrue(isGenerated(board.cacheFile))
        assertFalse(isGenerated(board.file) || isGenerated(board.fillFile))
        val filled = design.withFile(board.cacheFile, byteArrayOf(1)).withFile(".cache/.gitignore", byteArrayOf(2))
        repository.writeProject("", filled, null)
        assertTrue(repository.paths.none(::isGenerated))
        repository.writeProject("", design, filled)
        assertTrue(repository.written.none(::isGenerated))
    }

    @Test
    fun aProjectWithoutItsOwnFileIsNone() = runTest {
        repository.held["boards/board.dittotrace"] = byteArrayOf()
        assertFailsWith<dittotrace.project.ProjectError> { repository.readProject("") }
    }

    @Test
    fun projectsAreFoundByTheFileTheyStartFrom() = runTest {
        val head = design.toDirectory().getValue(ProjectHead.FILE)
        for (path in listOf("b/two", "a", "a/libraries/inside", "deep/er/one")) repository.held["$path/${ProjectHead.FILE}"] = head
        repository.held["whole/${ProjectHead.FILE}"] = design.toFile()
        repository.held["a/boards/board.dittotrace"] = head
        assertEquals(listOf("a", "b/two", "deep/er/one").map { "$it/${ProjectHead.FILE}" }, repository.projects())
        assertEquals(emptyList(), InMemory().projects())
    }

    @Test
    fun aProjectIsCalledAsItsDirectoryOrItsRepository() {
        assertEquals("amp", projectTitle("github://someone/things/amp/${ProjectHead.FILE}"))
        assertEquals("things", projectTitle("github://someone/things/${ProjectHead.FILE}"))
        assertEquals("amp", projectTitle("C:\\designs\\amp\\${ProjectHead.FILE}"))
    }

    private companion object {
        /** The project's own file, what is in its directories, and what these name elsewhere. */
        const val MOST_ROUNDS = 3
    }
}

/** A repository that remembers what was asked of it. */
private class InMemory : RepositoryFiles {
    val held = HashMap<String, ByteArray>()
    val asked = ArrayList<String>()
    val written = ArrayList<String>()
    var rounds = 0

    override val paths: Set<String> get() = held.keys.toSet()

    override suspend fun read(paths: Set<String>): Map<String, ByteArray> {
        rounds++
        asked += paths
        return held.filterKeys { it in paths }
    }

    override suspend fun write(files: Map<String, ByteArray?>) {
        written += files.keys
        for ((path, content) in files) if (content == null) held -= path else held[path] = content
    }
}
