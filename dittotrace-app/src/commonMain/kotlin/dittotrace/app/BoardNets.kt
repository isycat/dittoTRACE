package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.board.editing.Alike
import dittotrace.board.lengths.NetList
import dittotrace.board.lengths.NetState
import dittotrace.model.compareNatural
import dittotrace.model.isGeneratedNetName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

private enum class NetsShown { UNROUTED, ALL }

/**
 * The nets of a board: those with connections missing, or all of them with the lengths of their tracks. While a run is under way they are
 * as far as that says what is [left].
 */
@Composable
internal fun BoardNets(open: OpenBoard, left: StillToRoute?, choice: BoardChoice, menu: () -> List<MenuEntry>) {
    var shown by remember { mutableStateOf(NetsShown.UNROUTED) }
    var search by remember { mutableStateOf("") }
    var unfolded by remember { mutableStateOf(emptySet<String>()) }
    // The last list stays until the next one is there, so that nothing flickers while a track is kept.
    val list by produceState<NetList?>(null, open) { value = withContext(Dispatchers.Default) { open.nets } }
    PanelChoice(listOf(Choice(NetsShown.UNROUTED, "Unrouted"), Choice(NetsShown.ALL, "All")), shown, { shown = it })
    SearchField(search, { search = it }, "Filter nets")
    val known = list?.nets ?: return LoadingMark()
    val nets = remember(known, left) { left?.netsOf(open) ?: known }
    val rows = remember(nets, shown, search, unfolded) { netRows(nets, shown == NetsShown.UNROUTED, search.trim(), unfolded) }
    if (rows.isEmpty()) {
        EmptyState(if (search.isBlank() && shown == NetsShown.UNROUTED) "Every net is routed" else "No net found")
    } else {
        Box(Modifier.escapeLeaves(choice.nets.isNotEmpty()) { choice.nets = emptySet() }) {
            Tree(
                items = rows,
                chosen = rows.map {
                    it.key
                }.filterTo(HashSet()) { row -> nets.of(row).let { it.isNotEmpty() && choice.nets.containsAll(it) } },
                onChoose = { chosen ->
                    choice.choose(emptySet())
                    choice.nets = chosen.flatMapTo(HashSet()) { nets.of(it) }
                },
                onOpen = { row, isOpen -> if (row is NetRow.Group) unfolded = if (isOpen) unfolded + row.name else unfolded - row.name },
                ordered = false,
                menu = { row ->
                    val pressed = nets.of(row)
                    if (!choice.nets.containsAll(pressed)) choice.nets = pressed.toSet()
                    menu()
                },
                letters = false,
            )
        }
    }
}

/** The numbers of the nets that [row] stands for. */
private fun List<NetState>.of(row: NetRow): List<Int> = when (row) {
    is NetRow.One -> listOf(row.net)
    is NetRow.Group -> filter { it.connections > 0 && Alike.groupOfNet(it.name) == row.name }.map { it.net }
}

/** A row of the nets: a group by its name, or a net by its number. */
internal sealed interface NetRow {
    data class Group(val name: String) : NetRow

    data class One(val net: Int) : NetRow
}

/**
 * The rows for [nets], or for those among them that are still [toRoute], with [search] in their names. Nets whose names differ only at
 * their end are in a group, which shows them where it is one of the [unfolded] or something is searched for. Those with a name of
 * their own come first. Pins that go nowhere are only there while their own pads are still to be joined.
 */
internal fun netRows(nets: List<NetState>, toRoute: Boolean, search: String, unfolded: Set<String> = emptySet()): List<TreeItem<NetRow>> {
    val shown = nets
        .filter { it.connections > 0 && (if (toRoute) !it.isWhole else !it.isOfOnePin) && it.name.contains(search, ignoreCase = true) }
        .sortedWith(compareBy<NetState> { isGeneratedNetName(it.shortName) }.thenComparator { a, b -> compareNatural(a.name, b.name) })

    fun row(net: NetState, level: Int) = TreeItem<NetRow>(
        NetRow.One(net.net),
        net.name.removePrefix("/"),
        level,
        detail = if (toRoute) {
            lines(net.missing)
        } else if (net.isWhole) {
            tenths(net.length.total)
        } else {
            "to route"
        },
        icon = TraceIcons.Tracks,
    )
    return shown.groupBy { Alike.groupOfNet(it.name) }.flatMap { (name, members) ->
        if (members.size == 1) return@flatMap listOf(row(members.single(), 0))
        val isOpen = name in unfolded || search.isNotEmpty()
        val detail = if (toRoute) lines(members.sumOf { it.missing }) else "${members.size} nets"
        val title = name.removePrefix("/").trimEnd('_', '-')
        val group = TreeItem<NetRow>(NetRow.Group(name), title, detail = detail, open = isOpen, icon = TraceIcons.Net)
        listOf(group) + if (isOpen) members.map { row(it, 1) } else emptyList()
    }
}

/** Whether it is the net of a pin that the schematic joins to nothing. Such a pin can still have several pads. */
private val NetState.isOfOnePin: Boolean get() = shortName.startsWith("unconnected-(")

private val NetState.shortName: String get() = name.substringAfterLast('/')

private fun lines(count: Int) = if (count == 1) "1 line" else "$count lines"

/** A length of the board in tenths of a millimetre, as `12.4 mm`. */
internal fun tenths(length: Double): String = (length / UNITS_IN_TENTH).roundToLong().let { "${it / TEN}.${it % TEN} mm" }

/** How long tracks are together, as `6.55 m`, or in tenths of a millimetre where that is less than a metre. */
internal fun tracksInWords(length: Double): String =
    if (length < UNITS_IN_METRE) tenths(length) else millimetres(length / MILLIMETRES_IN_METRE).replace(" mm", " m")

private const val UNITS_IN_METRE = 1e9
private const val MILLIMETRES_IN_METRE = 1000
private const val UNITS_IN_TENTH = 100_000.0
private const val TEN = 10

/** A length of the board as text, as `12.35 mm`. */
internal fun millimetres(length: Double): String {
    val hundredths = (length / UNITS_IN_HUNDREDTH).roundToLong()
    return "${hundredths / HUNDRED}.${(hundredths % HUNDRED).toString().padStart(2, '0')} mm"
}

private const val UNITS_IN_HUNDREDTH = 10_000.0
private const val HUNDRED = 100

/** A size of the board in as few digits as tell it, as `0.25 mm`. */
internal fun shortMillimetres(size: Int): String {
    val thousandths = (size / UNITS_IN_THOUSANDTH).roundToLong()
    val rest = (thousandths % THOUSAND).toString().padStart(3, '0').trimEnd('0')
    return "${thousandths / THOUSAND}${if (rest.isEmpty()) "" else ".$rest"} mm"
}

private const val UNITS_IN_THOUSANDTH = 1_000.0
private const val THOUSAND = 1_000
