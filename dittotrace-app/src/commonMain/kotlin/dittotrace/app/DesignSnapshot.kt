package dittotrace.app

import com.isycat.editormodule.extension.DocumentSnapshot
import dittotrace.project.Project
import dittotrace.project.ProjectHead
import dittotrace.project.SavingStep
import dittotrace.project.savingSteps
import toolkit.files.FilePath
import toolkit.files.FileStore

/**
 * The design as it was [taken] to be saved: as a project directory where it is written to the file that one starts from,
 * and else as one file. Of a directory only what changed since [before] is written, which is what the file at [home] holds.
 */
internal class DesignSnapshot(
    private val taken: Project,
    private val before: Project?,
    private val home: FilePath,
    private val onSaved: (FilePath, Project) -> Unit,
) : DocumentSnapshot {
    override suspend fun write(files: FileStore, file: FilePath) {
        val directory = file.parent
        if (file.name != ProjectHead.FILE || directory == null) return files.write(file, taken.toFile())
        for (step in taken.savingSteps(before?.takeIf { file == home })) {
            val path = step.path.split('/').fold(directory, FilePath::resolve)
            when (step) {
                is SavingStep.Write -> files.write(path, step.content)
                is SavingStep.Remove -> files.delete(path)
            }
        }
    }

    override fun savedAs(file: FilePath) = onSaved(file, taken)
}
