package dittotrace.app

import dittotrace.project.ImportedProject
import dittotrace.project.OpenedProject
import dittotrace.project.Project
import dittotrace.project.ProjectDirectory
import dittotrace.project.ProjectError
import dittotrace.project.ProjectHead
import dittotrace.project.SAVE_FILE
import dittotrace.project.SaveMark
import dittotrace.project.importKicadProject
import dittotrace.project.isHeadFile
import dittotrace.project.openProject
import dittotrace.project.openWholeProject
import dittotrace.project.watchedFiles
import dittotrace.project.withUnmatchedMarked
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore

/** The ending of a design in one file, and of the file that a design in a directory starts from. */
internal const val DESIGN_ENDING = "dittotrace"

/** The ending of KiCad's project files, which can be brought in. */
internal const val KICAD_ENDING = "kicad_pro"

/** Whether [directory] is that of a design. */
internal suspend fun holdsDesign(files: FileStore, directory: FilePath): Boolean =
    files.kind(directory.resolve(ProjectHead.FILE)) == FileKind.FILE

/** The directory of the project that starts from [file], or null where it is no such file. */
internal suspend fun projectOf(files: FileStore, file: FilePath): FilePath? =
    file.parent?.takeIf { file.name == ProjectHead.FILE && files.kind(file) == FileKind.FILE && isHeadFile(files.read(file)) }

/** Whether a design is a project directory where it is kept at [place], and else one file. */
internal fun isProjectPlace(place: FilePath): Boolean =
    onGitHub(place) != null || !place.name.endsWith(".$DESIGN_ENDING", ignoreCase = true)

/** Reads the design in [file]: one file with all of it, the directory of a project, or the file at the top of that. */
internal suspend fun readDesign(files: FileStore, file: FilePath): Project {
    onGitHub(file)?.let { return TraceProgram.git.filesOf(it).readProject(it.directoryPath()) }
    if (files.kind(file) == FileKind.DIRECTORY) return openProject(ReadDirectory.of(files, file)).project
    val own = files.read(file)
    return if (isHeadFile(own)) openProject(directoryOf(files, file)).project else Project.read(own)
}

/**
 * Reads the project in [directory] as one save left it, for other programs than the one that saves it. Gives null where a save is under
 * way, was broken off, or came in between: then it is to be read again later. Stops with a [ProjectError] where one of its sheets or
 * boards is not there. [SAVE_FILE] in the directory changes whenever a save is complete, and [watchedFiles] has all that can change.
 */
suspend fun readSavedProject(files: FileStore, directory: FilePath): OpenedProject? {
    suspend fun mark(): ByteArray? {
        val file = SAVE_FILE.split('/').fold(directory, FilePath::resolve)
        return if (files.kind(file) == null) null else files.read(file)
    }
    val before = mark()
    if (!SaveMark.isComplete(before)) return null
    val read = try {
        ReadDirectory.of(files, directory)
    } catch (problem: FileProblem) {
        // A save can take a file away that was listed just before.
        if (mark().contentEquals(before)) throw problem
        return null
    }
    return if (mark().contentEquals(before)) openWholeProject(read) else null
}

internal suspend fun readKicad(files: FileStore, file: FilePath): ImportedProject {
    val read = importKicadProject(directoryOf(files, file), file.name)
    val schematic = read.project.loadSchematic() ?: return read
    val project = read.project.withUnmatchedMarked(sourceOf(schematic)).withLabelsRead()
    return read.run { ImportedProject(project, notCarried, others, outside, missing) }
}

private suspend fun directoryOf(files: FileStore, file: FilePath): ProjectDirectory =
    ReadDirectory.of(files, checkNotNull(file.parent) { "$file is in no directory" })

/** A directory whose files are read ahead, as the kernel asks for them without waiting. */
private class ReadDirectory(private val contents: Map<String, ByteArray>, private val names: Map<String, List<String>>) : ProjectDirectory {
    override fun read(path: String): ByteArray? = contents[path]

    override fun list(path: String): List<String> = names[path.trimEnd('/')].orEmpty()

    companion object {
        /** What Git keeps for itself, which is large and no part of a design. */
        private const val GIT = ".git"

        suspend fun of(files: FileStore, directory: FilePath): ReadDirectory {
            val contents = HashMap<String, ByteArray>()
            val names = HashMap<String, List<String>>()
            suspend fun read(at: FilePath, path: String) {
                val entries = files.entries(at).filter { it.path.name != GIT }
                names[path] = entries.map { if (it.kind == FileKind.DIRECTORY) "${it.path.name}/" else it.path.name }
                for (entry in entries) {
                    val inside = if (path.isEmpty()) entry.path.name else "$path/${entry.path.name}"
                    if (entry.kind == FileKind.DIRECTORY) read(entry.path, inside) else contents[inside] = files.read(entry.path)
                }
            }
            read(directory, "")
            return ReadDirectory(contents, names)
        }
    }
}
