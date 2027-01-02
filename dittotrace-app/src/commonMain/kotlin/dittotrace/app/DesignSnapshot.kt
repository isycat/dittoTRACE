package dittotrace.app

import com.isycat.editormodule.extension.DocumentSnapshot
import dittotrace.project.Project
import dittotrace.project.SavingStep
import dittotrace.project.savingSteps
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore

/**
 * The design as it was [taken] to be saved: as one file where its name has the ending of one, and else as a project directory. Of a directory only what
 * changed since [before] is written, which is what is at [home], and what [unfinished] saves may have left there.
 */
internal class DesignSnapshot(
    private val taken: Project,
    private val before: Project?,
    private val home: FilePath,
    private val unfinished: UnfinishedSaves,
    private val onSaved: (FilePath, Project) -> Unit,
) : DocumentSnapshot {
    override suspend fun write(files: FileStore, file: FilePath) {
        val known = before?.takeIf { file == home }
        onGitHub(file)?.let { return TraceProgram.git.filesOf(it).writeProject(it.directoryPath(), taken, known) }
        if (!isProjectPlace(file)) return writeAlone(files, file)
        for (step in unfinished.begun(file, taken, known)) {
            val path = step.path.split('/').fold(file, FilePath::resolve)
            when (step) {
                is SavingStep.Write -> files.write(path, step.content)
                is SavingStep.Remove -> files.delete(path)
            }
        }
    }

    private suspend fun writeAlone(files: FileStore, file: FilePath) {
        if (projectOf(files, file) != null) throw FileProblem("a project starts from the file with this name")
        files.write(file, taken.toFile())
    }

    override fun savedAs(file: FilePath) {
        unfinished.done(file)
        onSaved(file, taken)
    }
}

/** The saves of a design that were begun and are not known to have come to their end, of which any file can be on the disk. */
internal class UnfinishedSaves {
    private val begun = mutableMapOf<FilePath, List<Project>>()

    /** The steps of a save of [project] in [directory], where [before] was saved last. */
    fun begun(directory: FilePath, project: Project, before: Project?): List<SavingStep> {
        val earlier = begun[directory].orEmpty()
        begun[directory] = earlier + project
        return project.savingSteps(before, earlier)
    }

    fun done(directory: FilePath) {
        begun -= directory
    }
}
