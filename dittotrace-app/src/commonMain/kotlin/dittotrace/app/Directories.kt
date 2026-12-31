package dittotrace.app

import androidx.compose.runtime.Composable
import toolkit.files.FilePath

/** Asks for a directory of the computer, under a title. Null where the person chooses none. */
internal typealias AskForDirectory = suspend (title: String) -> FilePath?

/** How the window asks for a directory: a page of a browser has a way of its own. */
@Composable
internal expect fun directoryAsked(): AskForDirectory
