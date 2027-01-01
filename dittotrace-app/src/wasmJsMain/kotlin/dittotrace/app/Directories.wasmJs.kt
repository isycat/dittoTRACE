package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.editormodule.frame.BrowserComputerFiles
import com.isycat.editormodule.frame.DirectoriesOpen
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

/** The browser asks, and lets the program use the directory where it lies or gives it a copy. */
@Composable
internal actual fun directoryAsked(): AskForDirectory = { _ -> BrowserComputerFiles(systemHost).pickDirectory() }

internal actual val writesDirectories: Boolean get() = BrowserComputerFiles(systemHost).directories == DirectoriesOpen.IN_PLACE

@Composable
internal actual fun fileToSaveAsked(): AskForFile? = null

/** A page that is given a file sees none of those beside it, and a project has several, so the browser asks for the directory. */
@OptIn(DelicateCoroutinesApi::class)
internal actual fun HostDocuments.askKicad() {
    GlobalScope.launch(Dispatchers.Main) {
        attempt {
            val directory = BrowserComputerFiles(systemHost).pickDirectory() ?: return@attempt
            val inside = systemHost.files.entries(directory).map { it.path }
            open(checkNotNull(inside.find { it.extension == KICAD_ENDING }) { "${directory.name} has no KiCad project" })
        }.onFailure { problem = it.message }
    }
}

/** The browser gives a copy of the file, which goes again once it is read. */
@OptIn(DelicateCoroutinesApi::class)
internal actual fun HostDocuments.askDrawing(take: (DrawingFile) -> Unit) {
    GlobalScope.launch(Dispatchers.Main) {
        attempt {
            val computer = BrowserComputerFiles(systemHost)
            val picked = computer.pick(DrawingFile.PATTERNS).firstOrNull() ?: return@attempt
            val kept = computer.keep(picked)
            val contents = systemHost.files.read(kept)
            computer.discard(kept)
            take(DrawingFile(picked.name) { contents })
        }.onFailure { problem = it.message }
    }
}
