package dittotrace.app

import toolkit.files.FileEntry
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import kotlin.time.Clock

/**
 * The PDF files that were made for printing. Another program reads each of them, and nothing says when it is done, so they stay for a
 * while and are cleared away later, also those of earlier runs.
 */
internal class PrintedFiles(private val files: FileStore, private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {
    /** Writes [content] as a file called [name] in a directory of its own. */
    suspend fun add(name: String, content: ByteArray): FilePath {
        val directory = files.temporaryDirectory(START)
        clear(checkNotNull(directory.parent))
        return directory.resolve(name).also { files.write(it, content) }
    }

    /** Clears away what is old enough. */
    suspend fun clear() {
        // Only the system knows where they are.
        val directory = files.temporaryDirectory(START)
        files.delete(directory)
        clear(checkNotNull(directory.parent))
    }

    private suspend fun clear(place: FilePath) {
        attempt { files.entries(place) }.getOrNull().orEmpty().filter { it.isOld }.forEach { old ->
            // One that a program still holds open stays until the next time.
            attempt {
                files.entries(old.path).forEach { files.delete(it.path) }
                files.delete(old.path)
            }
        }
    }

    private val FileEntry.isOld: Boolean
        get() = kind == FileKind.DIRECTORY && path.name.startsWith(START) && now() - modified > LONG_ENOUGH

    private companion object {
        const val START = "dittotrace-print"

        /** An hour, in milliseconds: by then any program has opened its file. */
        const val LONG_ENOUGH = 3_600_000L
    }
}
