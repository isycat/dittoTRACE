package dittotrace.app

import androidx.compose.runtime.Composable
import toolkit.ui.LocalFileDialogs

@Composable
internal actual fun directoryAsked(): AskForDirectory {
    val dialogs = LocalFileDialogs.current
    return { title -> dialogs.chooseDirectory(title, null) }
}

@Composable
internal actual fun fileToSaveAsked(): AskForFile? {
    val dialogs = LocalFileDialogs.current
    return { title, suggested, about -> dialogs.saveFile(title, suggested, listOf("*.${suggested.extension}"), about) }
}
