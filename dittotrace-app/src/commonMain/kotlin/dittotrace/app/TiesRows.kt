package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Text
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Kind
import dittotrace.board.constraints.AddConstraint
import dittotrace.board.constraints.on
import dittotrace.board.constraints.repeats
import dittotrace.board.edited
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import kotlin.math.roundToInt

/** Rows for what holds [shape] on [board] as it is, each to be taken away. [keep] takes the board on by the name of the step. */
@Composable
internal fun TiesRows(shape: BoardShape, board: Board, keep: (String, Board) -> Unit) {
    board.tiesAbout(shape.id).forEachIndexed { i, tie ->
        PropertyRow(if (i == 0) "Held" else "") {
            Text(tie.said, Modifier.weight(1f))
            IconButton(DittoIcons.Close, "Let go of this", { keep("Let go", board.without(setOf(tie.id))) }, size = IconSize.Small, bare = true)
        }
    }
}

private val Constraint.said: String
    get() {
        val value = value ?: return kind.words
        return "${kind.words} ${if (kind.hasAngle) "$value°" else shortMillimetres(value.roundToInt())}"
    }

internal fun Board.without(ids: Set<Uuid>): Board = edited { for (id in ids) remove(this@without.handles.getValue(id)) }

/** What a right press offers to hold the [shapes] on [board] by, as far as it fits them. */
internal fun holdMenu(shapes: List<BoardShape>, board: Board, refuse: (String) -> Unit, keep: (String, Board) -> Unit): List<MenuEntry> {
    val present = board.all<Constraint>()
    val offers = HELD_BY.mapNotNull { it.on(shapes) }.filter { new -> present.none(new::repeats) }
    val ties = shapes.flatMap { board.tiesAbout(it.id) }.mapTo(HashSet()) { it.id }
    val rows = offers.map { tie ->
        MenuItem(tie.kind.words) {
            when (val made = AddConstraint(tie).applyTo(board)) {
                is Outcome.Refused -> refuse("What holds them already doesn't let them be so")
                is Outcome.Done -> keep(tie.kind.words, made.design)
            }
        }
    }
    return listOfNotNull(
        MenuItem("Hold", submenu = { rows }).takeIf { rows.isNotEmpty() },
        MenuItem("Let go of all that holds it") { keep("Let go", board.without(ties)) }.takeIf { ties.isNotEmpty() },
    )
}

/** What can be asked for of shapes as wholes, those first that need no number. */
private val HELD_BY = listOf(
    Kind.HORIZONTAL,
    Kind.VERTICAL,
    Kind.PARALLEL,
    Kind.PERPENDICULAR,
    Kind.COLLINEAR,
    Kind.TANGENT,
    Kind.CONCENTRIC,
    Kind.EQUAL_LENGTH,
    Kind.EQUAL_RADIUS,
    Kind.FIXED_LENGTH,
    Kind.FIXED_RADIUS,
    Kind.ANGULAR_DIMENSION,
)
