package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.editormodule.host.HostDocuments
import toolkit.ui.LocalFileDialogs

@Composable
internal actual fun directoryAsked(): AskForDirectory {
    val dialogs = LocalFileDialogs.current
    return { title -> dialogs.chooseDirectory(title, null) }
}

internal actual val writesDirectories: Boolean get() = true

@Composable
internal actual fun fileToSaveAsked(): AskForFile? {
    val dialogs = LocalFileDialogs.current
    return { title, suggested, about -> dialogs.saveFile(title, suggested, listOf("*.${suggested.extension}"), about) }
}

internal actual fun HostDocuments.askKicad() = askOpen(BRING_IN_TITLE, listOf("*.$KICAD_ENDING"), "KiCad projects", ::open)

internal actual fun HostDocuments.askDrawing(take: (DrawingFile) -> Unit) =
    askOpen(DrawingFile.TITLE, DrawingFile.PATTERNS, DrawingFile.KINDS) { path ->
        take(DrawingFile(path.name) { moduleContext.files.read(path) })
    }
