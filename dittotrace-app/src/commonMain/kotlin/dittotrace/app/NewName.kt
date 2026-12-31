package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.isycat.compose.ditto.Field

/**
 * The field of a dialog that asks for a name. It has the keyboard as the dialog opens. [problem] is what is said against
 * [name]. Enter does what the dialog is for.
 */
@Composable
internal fun NewName(name: String, problem: String?, onEnter: () -> Unit, onName: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Field(
        name,
        onName,
        "Name",
        Modifier.fillMaxWidth().focusRequester(focus),
        error = problem,
        onEnter = {
            onEnter()
            true
        },
        onDraft = { typed -> typed?.let(onName) },
    )
}
