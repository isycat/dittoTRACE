package dittotrace.app

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

/** Has Escape do [leave] where the keys go to a list, while something [isChosen] there. */
internal fun Modifier.escapeLeaves(isChosen: Boolean, leave: () -> Unit): Modifier = onKeyEvent { event ->
    val isUsed = isChosen && event.type == KeyEventType.KeyDown && event.key == Key.Escape
    if (isUsed) leave()
    isUsed
}
