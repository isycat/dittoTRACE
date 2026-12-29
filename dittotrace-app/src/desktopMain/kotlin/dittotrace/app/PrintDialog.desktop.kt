package dittotrace.app

import com.isycat.editormodule.host.systemHost
import dittotrace.pdf.askingToPrint
import toolkit.files.FilePath

internal actual val openOutside: ((file: FilePath, onFailure: (String) -> Unit) -> Unit)? get() = ::openForPerson

internal actual val HANDED_ON: String get() = "Opened for printing"

/** Where the pages lie that were printed last. */
private var last: FilePath? = null

/** The program that shows PDF files here prints them too, and many of these ask at once how. */
internal actual suspend fun printPdf(name: String, content: ByteArray, onFailure: (String) -> Unit) {
    val files = systemHost.files
    // One that is still being read stays, until the system clears its temporary files.
    last?.let { attempt { files.delete(it.resolve(name)) } }
    val directory = files.temporaryDirectory("dittotrace-print")
    last = directory
    val file = directory.resolve(name)
    files.write(file, content.askingToPrint())
    openForPerson(file, onFailure)
}

/** Opens [file] in the program that the person has for its kind. */
internal expect fun openForPerson(file: FilePath, onFailure: (String) -> Unit)
