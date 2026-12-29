package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Text
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.edited
import dittotrace.model.Uuid
import kotlin.math.roundToInt

/** Rows for what holds [shape] on [board] as it is, each to be taken away. [keep] takes the board on by the name of the step. */
@Composable
internal fun TiesRows(shape: BoardShape, board: Board, keep: (String, Board) -> Unit) {
    board.tiesAbout(shape.id).forEachIndexed { i, tie ->
        PropertyRow(if (i == 0) "Constraints" else "") {
            Text(tie.said, Modifier.weight(1f))
            IconButton(DittoIcons.Close, "Delete", {
                keep("Delete constraint", board.without(setOf(tie.id)))
            }, size = IconSize.Small, bare = true)
        }
    }
}

private val Constraint.said: String
    get() {
        val value = value ?: return kind.words
        return "${kind.words} ${if (kind.hasAngle) "$value°" else shortMillimetres(value.roundToInt())}"
    }

internal fun Board.without(ids: Set<Uuid>): Board = edited { for (id in ids) remove(this@without.handles.getValue(id)) }
