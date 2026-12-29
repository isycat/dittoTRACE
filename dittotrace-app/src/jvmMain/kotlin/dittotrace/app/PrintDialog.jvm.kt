package dittotrace.app

import toolkit.files.FilePath
import toolkit.shell.Outside

internal actual fun openForPerson(file: FilePath, onFailure: (String) -> Unit) {
    if (!Outside.open(file)) onFailure("No program here opens ${file.extension.uppercase()} files")
}
