package dittotrace.app

import kotlinx.coroutines.test.runTest
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.systemFiles
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PrintedFilesTest {
    private val files = systemFiles
    private var place: FilePath? = null

    /** The files of the computer, whose temporary ones lie in [place]. */
    private suspend fun inPlace(): FileStore {
        val place = files.temporaryDirectory("printing").also { place = it }
        var count = 0
        return object : FileStore by files {
            override suspend fun temporaryDirectory(prefix: String) = place.resolve("$prefix${count++}").also { files.makeDirectories(it) }
        }
    }

    @AfterTest
    fun cleanUp() {
        place?.let { java.io.File(it.text).deleteRecursively() }
    }

    @Test
    fun printedFilesGoOnceTheyAreOld() = runTest {
        val store = inPlace()
        val now = System.currentTimeMillis()
        val first = PrintedFiles(store) { now }.add("board.pdf", byteArrayOf(1))
        val other = checkNotNull(place).resolve("notes").also { files.makeDirectories(it) }
        val second = PrintedFiles(store) { now + 60_000 }.add("board.pdf", byteArrayOf(2))
        assertEquals(1, files.read(first).single(), "A program can still be opening it")

        PrintedFiles(store) { now + 2 * 3_600_000 }.clear()
        for (gone in listOf(first, second)) assertNull(files.kind(checkNotNull(gone.parent)))
        assertNotNull(files.kind(other))
        assertEquals(listOf("notes"), files.entries(checkNotNull(place)).map { it.path.name })
    }
}
