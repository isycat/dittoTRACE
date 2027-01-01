package dittotrace.app

import dittotrace.project.Project
import dittotrace.project.ProjectDirectory
import dittotrace.project.ProjectError
import dittotrace.project.ProjectHead
import dittotrace.project.SavingStep
import dittotrace.project.isHeadFile
import dittotrace.project.openProject
import dittotrace.project.savingSteps

/** The files of a repository that is not on this computer's disk. Paths start at its top, with `/` between their steps. */
internal interface RepositoryFiles {
    /** All files that are in it now. */
    val paths: Set<String>

    /** What each of [paths] holds, of those that are there. */
    suspend fun read(paths: Set<String>): Map<String, ByteArray>

    /** Writes what each file holds, and removes those with null. All of it is kept once this returns. */
    suspend fun write(files: Map<String, ByteArray?>)
}

/**
 * Reads the project in [directory], which is empty for the top of the repository and else ends in `/`. Files are asked for as the
 * project names them, many at a time, so that nothing else in the repository is read.
 */
internal suspend fun RepositoryFiles.readProject(directory: String): Project {
    val known = HashMap<String, ByteArray?>()
    val inside = paths.filter {
        it.startsWith(directory)
    }.mapTo(HashSet()) { it.removePrefix(directory) }.apply { removeAll(::isGenerated) }
    while (true) {
        val source = AskedFiles(known, inside)
        val opened = try {
            openProject(source).project
        } catch (error: ProjectError) {
            // With files that were not read yet, that is all that is wrong.
            if (source.asked.isEmpty()) throw error
            null
        }
        val asked = source.asked
        if (opened != null && asked.isEmpty()) return opened
        val read = read(asked.mapTo(HashSet()) { directory + it })
        asked.associateWithTo(known) { read[directory + it] }
    }
}

/** Saves [project] in [directory], where [before] is now, or null where no project is there. Only what changed is written. */
internal suspend fun RepositoryFiles.writeProject(directory: String, project: Project, before: Project?) {
    val files = project.savingSteps(before).filterNot { isGenerated(it.path) }.associate { step ->
        directory + step.path to (step as? SavingStep.Write)?.content
    }
    if (files.isNotEmpty()) write(files)
}

/** Whether the file at [path] in a project is worked out from the others, as filled copper is, and so no part of a repository. */
internal fun isGenerated(path: String): Boolean = path.startsWith(GENERATED)

private const val GENERATED = ".cache/"

/** Those of [paths] that projects start from, the nearest to the top first. One inside another project belongs to that. */
internal suspend fun RepositoryFiles.projects(): List<String> {
    val starts = paths.filter { it.substringAfterLast('/') == ProjectHead.FILE }
    val heads = (if (starts.isEmpty()) emptyMap() else read(starts.toSet())).filterValues(::isHeadFile).keys
    val found = ArrayList<String>()
    for (path in heads.sortedWith(compareBy({ path -> path.count { it == '/' } }, { it }))) {
        if (found.none { path.startsWith(it.removeSuffix(ProjectHead.FILE)) }) found += path
    }
    return found
}

/** What the project that starts from the file at [place] is called: as its directory, or as the repository where it is at its top. */
internal fun projectTitle(place: String): String = place.replace('\\', '/').substringBeforeLast('/', "").substringAfterLast('/')

/** The files that are [known] of those [inside] a directory. Which others are [asked] for is remembered. */
private class AskedFiles(private val known: Map<String, ByteArray?>, private val inside: Set<String>) : ProjectDirectory {
    val asked = LinkedHashSet<String>()

    override fun read(path: String): ByteArray? {
        if (path in inside && path !in known) asked += path
        return known[path]
    }

    override fun list(path: String): List<String> {
        val start = path.trimEnd('/').let { if (it.isEmpty()) "" else "$it/" }
        return inside.filter { it.startsWith(start) }.map { file ->
            val rest = file.removePrefix(start)
            if ('/' in rest) rest.substringBefore('/') + "/" else rest
        }.distinct()
    }
}
