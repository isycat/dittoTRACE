package dittotrace.app

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

/** Runs [onRename] by F2 while a row of a list has the keyboard, if [canRename]. */
internal fun Modifier.renameKey(canRename: Boolean, onRename: () -> Unit): Modifier = onKeyEvent { event ->
    val renames = canRename && event.key == Key.F2 && event.type == KeyEventType.KeyDown
    if (renames) onRename()
    renames
}
