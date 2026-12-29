package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.editormodule.frame.BrowserComputerFiles
import com.isycat.editormodule.host.systemHost

/** The browser asks, and lets the program use the directory where it lies or gives it a copy. */
@Composable
internal actual fun directoryAsked(): AskForDirectory = { _ -> BrowserComputerFiles(systemHost).pickDirectory() }

@Composable
internal actual fun fileToSaveAsked(): AskForFile? = null
