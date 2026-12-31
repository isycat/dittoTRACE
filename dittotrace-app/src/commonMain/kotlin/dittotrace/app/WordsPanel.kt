package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import dittotrace.board.Barcode
import dittotrace.board.BoardItem
import dittotrace.board.BoardText
import dittotrace.board.ItemKey
import dittotrace.board.editing.ChangeItems

/** What a text or a barcode on a board says, or null for anything else. */
internal val BoardItem.words: String?
    get() = when (this) {
        is BoardText -> content.text
        is Barcode -> text
        else -> null
    }

/** What this says as [words]. */
internal fun BoardItem.saying(words: String): BoardItem = when (this) {
    is BoardText -> copy(content = content.copy(text = words))
    is Barcode -> copy(text = words)
    else -> this
}

/** The one thing with words that is chosen, or null. */
internal fun DesignDocument.chosenWords(): BoardItem? =
    openBoard?.view?.board?.items?.let { items -> tools.choice.items.singleOrNull()?.let(items::find) }?.takeIf { it.words != null }

/** The words of the chosen [item]. An empty text is refused, as it couldn't be found again. */
@Composable
internal fun WordsPanel(item: BoardItem, choice: BoardChoice) = PropertyRows {
    PropertyRow("Text") {
        Field(
            item.words.orEmpty(),
            { words ->
                if (words.isNotBlank()) choice.items.forEach { choice.edit(ChangeItems(mapOf(ItemKey(it) to item.saying(words)))) }
            },
            "Text",
            Modifier.weight(1f),
            enabled = !item.isLocked,
        )
    }
}
