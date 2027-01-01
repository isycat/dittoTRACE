package dittotrace.app

import dittotrace.project.ImportedProject
import dittotrace.project.Project
import dittotrace.project.ProjectDirectory
import dittotrace.project.ProjectHead
import dittotrace.project.importKicadProject
import dittotrace.project.isHeadFile
import dittotrace.project.openProject
import dittotrace.project.withUnmatchedMarked
import toolkit.files.FileKind
import toolkit.files.FilePath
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
