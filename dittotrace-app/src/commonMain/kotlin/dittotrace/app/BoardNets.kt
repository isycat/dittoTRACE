package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.board.lengths.NetList
import dittotrace.board.lengths.NetState
import dittotrace.model.compareNatural
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

private enum class NetsShown { TO_ROUTE, ALL }

/** The nets of a board: those with connections missing, or all of them with the lengths of their tracks. */
@Composable
internal fun BoardNets(open: OpenBoard) {
    var shown by remember { mutableStateOf(NetsShown.TO_ROUTE) }
    var search by remember { mutableStateOf("") }
    // The last list stays until the next one is there, so that nothing flickers while a track is kept.
    val list by produceState<NetList?>(null, open) { value = withContext(Dispatchers.Default) { open.nets } }
    SegmentedChoice(listOf(Choice(NetsShown.TO_ROUTE, "To route"), Choice(NetsShown.ALL, "All, with lengths")), shown, { shown = it })
    SearchField(search, { search = it }, "Find a net")
    val nets = list?.nets ?: return LoadingMark()
    val rows = remember(nets, shown, search) { netRows(nets, shown == NetsShown.TO_ROUTE, search.trim()) }
    if (rows.isEmpty()) {
        EmptyState(if (search.isBlank() && shown == NetsShown.TO_ROUTE) "Everything is routed" else "No net found")
    } else {
        Tree(items = rows, chosen = emptySet(), onChoose = {}, ordered = false)
    }
}

/** The rows for [nets], or for those among them that are still [toRoute], with [search] in their names. */
internal fun netRows(nets: List<NetState>, toRoute: Boolean, search: String): List<TreeItem<Int>> = nets
    .filter { it.connections > 0 && (!toRoute || !it.isWhole) && it.name.contains(search, ignoreCase = true) }
    .sortedWith { a, b -> compareNatural(a.name, b.name) }
    .map { TreeItem(it.net, it.name.removePrefix("/"), detail = if (toRoute) "${it.missing} to route" else millimetres(it.length.total)) }

/** A length of the board as text, as `12.35 mm`. */
internal fun millimetres(length: Double): String {
    val hundredths = (length / UNITS_IN_HUNDREDTH).roundToLong()
    return "${hundredths / HUNDRED}.${(hundredths % HUNDRED).toString().padStart(2, '0')} mm"
}

private const val UNITS_IN_HUNDREDTH = 10_000.0
private const val HUNDRED = 100
