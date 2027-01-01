package dittotrace.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons
import dittotrace.project.Project
import dittotrace.project.ProjectHead

/** What a file of a project is to the person: its [name], and [about] and [icon] for its kind. [shows] is what of the design it holds. */
internal class FileItem(val name: String, val about: String, val icon: ImageVector, val shows: Shown? = null) {
    /** Something that can be brought into the view. */
    sealed interface Shown {
        data class Sheet(val file: String) : Shown

        data class Board(val file: String) : Shown
    }
}

/**
 * What the file at [path] in a repository is. [within] is the directory of the project there, empty for the top and else ending in `/`,
 * and [project] is that as it is open, called [title]. Where it doesn't have the file any more, its name says what it was.
 */
internal fun fileItem(path: String, within: String, project: Project?, title: String): FileItem {
    val clean = path.replace('\\', '/')
    if (!clean.startsWith(within)) return otherFile(clean)
    val file = clean.removePrefix(within)
    val board = project?.head?.boards?.find { it.file == file || it.fillFile == file }
    return when {
        file == ProjectHead.FILE -> FileItem(title, "Project", DittoIcons.AccountTree)
        board != null && file == board.file -> FileItem(board.name, "Board", StepIcons.Board, FileItem.Shown.Board(file))
        board != null -> FileItem(board.name, "Copper areas", ToolIcons.Area, FileItem.Shown.Board(board.file))
        else -> project?.sheetItem(file) ?: byDirectory(file, project)
    }
}

private fun Project.sheetItem(file: String): FileItem? {
    if (!file.endsWith(OWN_ENDING)) return null
    val place = loadSchematic()?.hierarchy?.places?.find { it.file == file } ?: return null
    return FileItem(place.name, "Sheet", DittoIcons.Description, FileItem.Shown.Sheet(file))
}

private fun byDirectory(file: String, project: Project?): FileItem = when {
    file.startsWith("schematic/") && file.endsWith(OWN_ENDING) -> FileItem(plain(file), "Sheet", DittoIcons.Description)
    file.startsWith("boards/") && file.endsWith(OWN_ENDING) -> FileItem(plain(file), "Board", StepIcons.Board)
    file.startsWith("boards/") && file.endsWith(".fill") -> FileItem(plain(file), "Copper areas", ToolIcons.Area)
    file.startsWith("parts/footprints/") -> FileItem(project.partName(file), "Footprint", SheetIcons.Part)
    file.startsWith("parts/symbols/") -> FileItem(project.partName(file), "Symbol", SheetIcons.Part)
    file.startsWith("parts/models/") -> FileItem(file.substringAfterLast('/'), "3D model", DittoIcons.ViewInAr)
    file.startsWith("libraries/") -> FileItem(file.substringAfterLast('/'), "Library", RulesIcons.Libraries)
    else -> otherFile(file)
}

private fun otherFile(path: String) = FileItem(path.substringAfterLast('/'), "File", DittoIcons.Draft)

/** What a footprint or symbol calls itself at the start of its [file], or else what the file is called after. */
private fun Project?.partName(file: String): String {
    val start = this?.files?.get(file)?.let { it.copyOf(minOf(it.size, START)).decodeToString() }
    return start?.let(OWN_NAME::find)?.groupValues?.get(1)?.substringAfter(':') ?: plain(file).withoutMark()
}

/** This name of a file in `parts/` without the digits at its end that tell it from others of its name. */
internal fun String.withoutMark(): String = replace(MARK, "")

private fun plain(file: String) = file.substringAfterLast('/').substringBeforeLast('.')

/** The ending of sheets, boards and the project's own file. */
internal const val OWN_ENDING = ".$DESIGN_ENDING"
private const val START = 400
private val OWN_NAME = Regex("""\((?:footprint|symbol)\s+"([^"]+)"""")
private val MARK = Regex("_[0-9a-f]{4,}$")
