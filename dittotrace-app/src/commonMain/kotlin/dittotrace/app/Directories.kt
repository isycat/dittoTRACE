package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.editormodule.host.HostDocuments
import toolkit.files.FilePath

/** Asks for a directory of the computer, under a title. Null where the person chooses none. */
internal typealias AskForDirectory = suspend (title: String) -> FilePath?

/** How the window asks for a directory: a page of a browser has a way of its own. */
@Composable
internal expect fun directoryAsked(): AskForDirectory

/** Whether a directory that the person chose can be written to. Some browsers only give a page a copy of it. */
internal expect val writesDirectories: Boolean

/** Asks where to save a file, which is [suggested] at first. Null where the person chooses none. */
internal typealias AskForFile = suspend (title: String, suggested: FilePath, about: String) -> FilePath?

/** How the window asks where to save a file, or null in a page, whose browser puts files where it is told to. */
@Composable
internal expect fun fileToSaveAsked(): AskForFile?

/** Asks which KiCad project becomes a new design, and opens that. */
internal expect fun HostDocuments.askKicad()

internal const val BRING_IN_TITLE = "Import from KiCad"
