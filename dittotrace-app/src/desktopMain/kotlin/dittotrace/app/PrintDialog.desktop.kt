package dittotrace.app

import com.isycat.editormodule.host.systemHost
import dittotrace.pdf.askingToPrint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import toolkit.files.FilePath

internal actual val openOutside: ((file: FilePath, onFailure: (String) -> Unit) -> Unit)? get() = ::openForPerson

internal actual val HANDED_ON: String get() = "Opened for printing"

/** The program that shows PDF files here prints them too, and many of these ask at once how. */
internal actual suspend fun printPdf(name: String, content: ByteArray, onFailure: (String) -> Unit) =
    openForPerson(PrintedFiles(systemHost.files).add(name, content.askingToPrint()), onFailure)

internal actual fun clearPrinted() {
    CoroutineScope(Background).launch { attempt { PrintedFiles(systemHost.files).clear() } }
}

/** Opens [file] in the program that the person has for its kind. */
internal expect fun openForPerson(file: FilePath, onFailure: (String) -> Unit)
