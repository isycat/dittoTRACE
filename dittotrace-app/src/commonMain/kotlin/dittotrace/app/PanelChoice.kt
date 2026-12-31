package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.SegmentedChoice

/** One of a few [choices] in a panel, which has all the width there is, so that none of their names is cut off. */
@Composable
internal fun <T> PanelChoice(choices: List<Choice<T>>, chosen: T, onChoose: (T) -> Unit) =
    SegmentedChoice(choices, chosen, onChoose, Modifier.fillMaxWidth(), fill = true)
