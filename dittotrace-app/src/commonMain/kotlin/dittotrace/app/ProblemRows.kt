package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem

/** A problem as a list shows it: what is wrong, and with [what]. */
internal class ProblemRow(val words: String, val what: String, val isError: Boolean)

/** A row of the list: a problem at its place [at], or the one that [count] equal problems lie in, of which that is the first. */
internal class FoldedRow(val at: Int, val count: Int = 1, val level: Int = 0, val isOpen: Boolean = false) {
    /** What tells it apart from the rows in it. */
    val key: Int get() = if (count > 1) -at - 1 else at
}

/** The [problems] in their order, with many equal ones in one row where the first of them is. Those in [open] show what lies in them. */
internal fun folded(problems: List<ProblemRow>, open: Set<String>): List<FoldedRow> {
    val alike = problems.indices.groupBy { problems[it].run { words to isError } }
    return alike.values.sortedBy { !problems[it.first()].isError }.flatMap { places ->
        if (places.size < FOLDED) return@flatMap places.map { FoldedRow(it) }
        val isOpen = problems[places.first()].words in open
        listOf(FoldedRow(places.first(), places.size, isOpen = isOpen)) +
            if (isOpen) places.map { FoldedRow(it, level = 1) } else emptyList()
    }
}

/** The places of the [problems] that the row with this [key] stands for: one, or all that lie in it. */
internal fun placesOf(key: Int, problems: List<ProblemRow>): List<Int> {
    val one = problems.getOrNull(if (key < 0) -key - 1 else key) ?: return emptyList()
    if (key >= 0) return listOf(key)
    return problems.indices.filter { problems[it].words == one.words && problems[it].isError == one.isError }
}

/**
 * The list of [problems], many equal ones folded into one row that says how many. [onChoose] hears the place of the one that is pressed,
 * [onLight] the places of those whose row is under the pointer.
 */
@Composable
internal fun ProblemRows(problems: List<ProblemRow>, chosen: Int?, onLight: (List<Int>) -> Unit = {}, onChoose: (Int?) -> Unit) {
    var lit by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(lit, problems) {
        onLight(lit?.let { placesOf(it, problems) }.orEmpty())
        onDispose { onLight(emptyList()) }
    }
    var open by remember { mutableStateOf(emptySet<String>()) }
    // The one that is looked at is never folded away.
    val shown = open + listOfNotNull(chosen?.let(problems::getOrNull)?.words)
    fun turn(key: Int) {
        val words = problems[-key - 1].words
        if (words in shown && chosen?.let(problems::getOrNull)?.words == words) onChoose(null)
        open = if (words in shown) open - words else open + words
    }
    ItemList(
        folded(problems, shown).map { row ->
            val problem = problems[row.at]
            ListItem(
                row.key,
                problem.words,
                value = if (row.count > 1) "${row.count}" else "",
                picture = { LevelIcon(problem.isError) },
                about = if (row.count > 1) "" else problem.what,
                open = row.isOpen.takeIf { row.count > 1 },
                level = row.level,
            )
        },
        chosen,
        { key -> if (key != null && key < 0) turn(key) else onChoose(key) },
        onOpen = { key, _ -> turn(key) },
        onLight = { lit = it },
    )
}

@Composable
internal fun LevelIcon(isError: Boolean) = Icon(
    if (isError) DittoIcons.Error else DittoIcons.Warning,
    label = if (isError) "Error" else "Warning",
    tint = if (isError) Ditto.colors.error else Ditto.colors.warning,
)

/** So many equal problems fold into one row. */
private const val FOLDED = 4
