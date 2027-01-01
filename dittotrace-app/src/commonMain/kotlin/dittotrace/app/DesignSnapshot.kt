package dittotrace.app

import com.isycat.editormodule.extension.DocumentSnapshot
import dittotrace.project.Project
import dittotrace.project.SavingStep
import dittotrace.project.savingSteps
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore

/**
 * The design as it was [taken] to be saved: as one file where its name has the ending of one, and else as a project directory. Of a directory only what changed since [before] is written, which is what is at [home].
 */
internal class DesignSnapshot(
    private val taken: Project,
    private val before: Project?,
    private val home: FilePath,
    private val onSaved: (FilePath, Project) -> Unit,
) : DocumentSnapshot {
    override suspend fun write(files: FileStore, file: FilePath) {
        val known = before?.takeIf { file == home }
        onGitHub(file)?.let { return TraceProgram.git.filesOf(it).writeProject(it.directoryPath(), taken, known) }
        if (!isProjectPlace(file)) return writeAlone(files, file)
        for (step in taken.savingSteps(known)) {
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

    override fun savedAs(file: FilePath) = onSaved(file, taken)
}
