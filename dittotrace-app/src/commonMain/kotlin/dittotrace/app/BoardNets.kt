package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.board.editing.Alike
import dittotrace.board.lengths.EqualNets
import dittotrace.board.lengths.NetList
import dittotrace.board.lengths.NetState
import dittotrace.model.compareNatural
import dittotrace.model.isGeneratedNetName
import dittotrace.painting.Kept
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

private enum class NetsShown { UNROUTED, ALL }

/**
 * The nets of a board: those with connections missing, or all of them with the lengths of their tracks. While a run is under way they are
 * as far as that says what is [left].
 */
@Composable
internal fun BoardNets(document: DesignDocument, open: OpenBoard, left: StillToRoute?, menu: () -> List<MenuEntry>) {
    val choice = document.tools.choice
    var shown by remember { mutableStateOf(NetsShown.UNROUTED) }
    var search by remember { mutableStateOf("") }
    var unfolded by remember { mutableStateOf(emptySet<NetRow>()) }
    // The last list stays until the next one is there, so that nothing flickers while a track is kept.
    val list by produceState<NetList?>(null, open) { value = withContext(Background) { open.nets } }
    PanelChoice(listOf(Choice(NetsShown.UNROUTED, "Unrouted"), Choice(NetsShown.ALL, "All")), shown, { shown = it })
    SearchField(search, { search = it }, "Filter nets")
    val known = list?.nets ?: return LoadingMark()
    val nets = remember(known, left) { left?.netsOf(open) ?: known }
    val equal = document.equal.all.takeIf { shown == NetsShown.ALL && left == null }.orEmpty()
    val groups = remember(nets, document.project, document.board, equal) {
        NetGroups.of(RulesEdits(document).classes, nets.map { it.name }).filter { !it.group.isDefault }.map { of ->
            NetGroup(of.group, of.sizes, of.nets, equal.find { it.group == of.group.name })
        }
    }
    val rows = remember(nets, groups, shown, search, unfolded) {
        netRows(nets, shown == NetsShown.UNROUTED, search.trim(), unfolded, groups)
    }
    if (rows.isEmpty()) {
        EmptyState(if (search.isBlank() && shown == NetsShown.UNROUTED) "Every net is routed" else "No net found")
    } else {
        val names = remember(nets, choice.nets) { nets.filter { it.net in choice.nets }.mapTo(HashSet()) { it.name } }
        NetTree(
            rows,
            NetPicks(names, names, { nets.of(it, groups) }) { chosen ->
                choice.choose(emptySet())
                choice.nets = nets.filter { it.name in chosen }.mapTo(HashSet()) { it.net }
            },
            { row, isOpen -> unfolded = if (isOpen) unfolded + row else unfolded - row },
            document.tools.grouping,
            menu,
        ) { names -> document.sight.pointed = Kept(nets = nets.filter { it.name in names }.mapTo(HashSet()) { it.net }) }
    }
}

/**
 * Which nets are [lit] in a list of them, and which of these were [chosen] in it. [of] names the nets that a row stands for, and
 * [choose] chooses others.
 */
internal class NetPicks(val lit: Set<String>, val chosen: Set<String>, val of: (NetRow) -> Set<String>, val choose: (Set<String>) -> Unit)

/** The [rows] of a list of nets. A right press chooses its row, unless it is already, and then opens the [menu]. */
@Composable
internal fun NetTree(
    rows: List<TreeItem<NetRow>>,
    picks: NetPicks,
    onOpen: (NetRow, Boolean) -> Unit,
    grouping: NetGrouping,
    menu: () -> List<MenuEntry>,
    /** Hears which nets the row under the pointer stands for. */
    onLight: (Set<String>) -> Unit = {},
) {
    var pressed by remember { mutableStateOf(emptySet<NetRow>()) }
    val lit = litRows(rows, picks, pressed)
    // The row of a name is another one, so it comes once the keyboard is back with the list.
    var named by remember { mutableStateOf<Pair<NetRow.OfRules, String>?>(null) }
    LaunchedEffect(named) {
        val (row, name) = named ?: return@LaunchedEffect
        named = null
        grouping.rename(row.name, name)
        if (rows.any { it.key == row && it.open == true }) onOpen(NetRow.OfRules(name.trim()), true)
    }
    DisposableEffect(Unit) { onDispose { onLight(emptySet()) } }
    Box(Modifier.escapeLeaves(picks.lit.isNotEmpty()) { picks.choose(emptySet()) }) {
        Tree(
            items = rows,
            chosen = lit,
            onChoose = { keys ->
                pressed = keys
                picks.choose(keys.flatMapTo(HashSet()) { picks.of(it) })
            },
            onOpen = onOpen,
            // Only groups of the rules have a name to type.
            onRename = { row: NetRow, name: String ->
                if (row is NetRow.OfRules) named = row to name
            }.takeIf { lit.any { it is NetRow.OfRules } },
            ordered = false,
            menu = { row ->
                val pressed = picks.of(row)
                if (!picks.chosen.containsAll(pressed)) picks.choose(pressed)
                menu()
            },
            letters = false,
            onLight = { row -> onLight(row?.let(picks.of).orEmpty()) },
        )
    }
}

/**
 * Which of [rows] are lit: those [pressed], while they still stand for what is chosen, or else all whose nets are. A group that is lit
 * stands for its nets, which are not lit besides.
 */
internal fun litRows(rows: List<TreeItem<NetRow>>, picks: NetPicks, pressed: Set<NetRow>): Set<NetRow> {
    val there = rows.map { it.key }.filterTo(LinkedHashSet()) { it in pressed }
    if (there.isNotEmpty() && there.flatMapTo(HashSet()) { picks.of(it) } == picks.lit) return there
    val lit = HashSet<NetRow>()
    var isInLitGroup = false
    for (row in rows) {
        if (row.level == 0) isInLitGroup = false
        val nets = picks.of(row.key)
        if (isInLitGroup || nets.isEmpty() || !picks.lit.containsAll(nets)) continue
        lit += row.key
        isInLitGroup = row.open != null
    }
    return lit
}

/** The names of the nets that [row] stands for, where [groups] are those of the rules. */
private fun List<NetState>.of(row: NetRow, groups: List<NetGroup>): Set<String> = when (row) {
    is NetRow.One -> setOf(row.name)
    is NetRow.OfRules -> filter { it.connections > 0 }.mapTo(HashSet()) { it.name }.also { it.retainAll(groups.netsOf(row)) }
    is NetRow.Group -> outside(groups).filter { !it.isUnnamed && Alike.groupOfNet(it.name) == row.name }.mapTo(HashSet()) { it.name }
    NetRow.Unnamed -> outside(groups).filter { it.isUnnamed && !(it.isOfOnePin && it.isWhole) }.mapTo(HashSet()) { it.name }
}

/** Those that join something and are in none of the [groups]. */
private fun List<NetState>.outside(groups: List<NetGroup>): List<NetState> {
    val grouped = groups.flatMapTo(HashSet()) { it.nets }
    return filter { it.connections > 0 && it.name !in grouped }
}

/** The nets of the group that [row] stands for. */
internal fun List<NetGroup>.netsOf(row: NetRow.OfRules): Set<String> = find { it.group.name == row.name }?.nets.orEmpty().toSet()

/** A row of the nets: a group of the rules, one of names that are alike, or a net, each by its name, and all those without one. */
internal sealed interface NetRow {
    data class OfRules(val name: String) : NetRow

    data class Group(val name: String) : NetRow

    data class One(val name: String) : NetRow

    data object Unnamed : NetRow
}

/**
 * The rows for [nets], or for those among them that are still [toRoute], with [search] in their names. Nets whose names differ only at
 * their end are in a group, which shows them where it is one of the [unfolded] or something is searched for. Those without a
 * name of their own are together in the last row. Pins that go nowhere are only there while their own pads are still to be joined.
 */
internal fun netRows(
    nets: List<NetState>,
    toRoute: Boolean,
    search: String,
    unfolded: Set<NetRow> = emptySet(),
    groups: List<NetGroup> = emptyList(),
): List<TreeItem<NetRow>> {
    val shown = nets
        .filter { it.connections > 0 && if (toRoute) !it.isWhole else !it.isOfOnePin }
        .sortedWith({ a, b -> compareNatural(a.name, b.name) })
    val grouped = groups.flatMapTo(HashSet()) { it.nets }
    val (unnamed, free) = shown.filter { it.name !in grouped && it.name.contains(search, ignoreCase = true) }.partition { it.isUnnamed }

    fun inWords(members: List<NetState>) = if (toRoute) lines(members.sumOf { it.missing }) else many(members.size, "net")

    fun row(net: NetState, level: Int): TreeItem<NetRow> {
        val end = groups.firstNotNullOfOrNull { it.equal?.endOf(net.net) } ?: RowEnd(net.inWords(toRoute))
        return TreeItem(
            NetRow.One(net.name),
            net.name.removePrefix("/"),
            level,
            detail = end.detail,
            icon = TraceIcons.Tracks,
            trail = end.trail,
        )
    }

    fun group(key: NetRow, title: String, members: List<NetState>): List<TreeItem<NetRow>> {
        val isOpen = key in unfolded || search.isNotEmpty()
        return listOf(TreeItem(key, title, detail = inWords(members), open = isOpen, icon = TraceIcons.Net)) +
            if (isOpen) members.map { row(it, 1) } else emptyList()
    }

    return groupRows(shown, { it.name }, NetsSought(groups, search, unfolded), ::inWords, ::row) +
        free.groupBy { Alike.groupOfNet(it.name) }.flatMap { (name, members) ->
            if (members.size == 1) return@flatMap listOf(row(members.single(), 0))
            group(NetRow.Group(name), name.removePrefix("/").trimEnd('_', '-'), members)
        } + if (unnamed.isEmpty()) emptyList() else group(NetRow.Unnamed, "Unnamed", unnamed)
}

/** Which rows of a list of nets are wanted: the [groups] of the rules, what is searched for, and what is [unfolded]. */
internal class NetsSought(val groups: List<NetGroup>, val search: String, val unfolded: Set<NetRow>)

/**
 * The rows for the groups of the rules, each with those of [nets] that are in it, or with those of them that have what is [sought] in their names
 * where its own has not. One without any is left out.
 */
internal fun <N> groupRows(
    nets: List<N>,
    name: (N) -> String,
    sought: NetsSought,
    inWords: (List<N>) -> String,
    row: (N, Int) -> TreeItem<NetRow>,
): List<TreeItem<NetRow>> {
    val groupOf = HashMap<String, String>()
    for (of in sought.groups) of.nets.associateWithTo(groupOf) { of.group.name }
    val members = nets.groupBy { groupOf[name(it)] }
    val search = sought.search
    return sought.groups.flatMap { of ->
        val all = members[of.group.name].orEmpty()
        val found = if (of.title.contains(search, ignoreCase = true)) all else all.filter { name(it).contains(search, ignoreCase = true) }
        if (found.isEmpty()) return@flatMap emptyList()
        val key = NetRow.OfRules(of.group.name)
        val isOpen = key in sought.unfolded || search.isNotEmpty()
        val end = of.equal?.end ?: RowEnd(inWords(found))
        listOf(
            TreeItem<NetRow>(
                key,
                of.title,
                detail = end.detail,
                open = isOpen,
                icon = TraceIcons.Swatch,
                color = of.group.ink,
                trail = end.trail,
            ),
        ) +
            if (isOpen) found.map { row(it, 1) } else emptyList()
    }
}

/** What stands at the end of a row: [words], in the colour of a warning where they are one. */
internal class RowEnd(val words: String, val isWarning: Boolean = false) {
    val detail: String get() = if (isWarning) "" else words
    val trail: (@Composable () -> Unit)?
        get() = if (isWarning) ({ Text(words, style = Ditto.type.caption, color = Ditto.colors.warning) }) else null
}

/** What is still to be done for this net, or how long it is where that is not asked for. */
private fun NetState.inWords(toRoute: Boolean) = when {
    toRoute -> lines(missing)
    isWhole -> tenths(length.total)
    else -> "to route"
}

/** What the row of the group says of these nets, or null while there aren't two of them to compare. */
private val EqualNets.end: RowEnd?
    get() = when {
        nets.count { it.isWhole } < 2 -> null
        areEqual -> RowEnd("equal")
        else -> RowEnd("${words(apart)} apart", isWarning = true)
    }

private fun EqualNets.endOf(net: Int): RowEnd? = nets.find { it.net == net }?.let { RowEnd(lengthOf(it), isShort(it)) }

/** Whether it is the net of a pin that the schematic joins to nothing. Such a pin can still have several pads. */
private val NetState.isOfOnePin: Boolean get() = shortName.startsWith("unconnected-(")

/** Whether the net has no name of its own. */
private val NetState.isUnnamed: Boolean get() = isGeneratedNetName(shortName)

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
