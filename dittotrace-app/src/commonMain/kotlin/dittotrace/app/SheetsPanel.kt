package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.model.UuidPath
import dittotrace.schematic.SheetPlace

/** The parts of one [kind] on a sheet, which stand in a row of their own. */
internal data class PartGroup(val sheet: UuidPath, val kind: String)

/** All sheets of [document] with their parts under its title, and what is found by a search. [onLight] hears the parts under the pointer. */
@Composable
internal fun Sheets(document: DesignDocument, open: OpenSchematic, shown: SheetPlace, onLight: (Set<PartKey>) -> Unit) {
    val (tools, problems) = document.sheetTools to document.sheetProblems
    val sights = tools.sights
    var search by remember { mutableStateOf("") }
    // Sheets begin unfolded and groups of parts folded: this holds those that are the other way round.
    var turned by remember { mutableStateOf(emptySet<Any>()) }
    SearchField(search, { search = it }, "Find a part, net or sheet")
    val wanted = search.trim()
    val counts = remember(problems.found, problems.isOn) {
        problems.found.takeIf { problems.isOn }.orEmpty().groupingBy { it.sheet }.eachCount()
    }
    val folding = Folding(turned, tools.groupsByType)
    val items = remember(open, document.title, wanted, turned, folding.isByType, counts) {
        if (wanted.isEmpty()) open.rowsUnder(document.title, folding, counts) else open.rowsFor(wanted)
    }
    val lit = open.rowsOf(shown.path, sights[shown.path].chosen)
    DisposableEffect(Unit) { onDispose { onLight(emptySet()) } }
    Box(Modifier.escapeLeaves(sights[shown.path].chosen.isNotEmpty()) { sights[shown.path].choose(emptySet(), emptyList()) }) {
        Tree(
            items = items,
            chosen = lit.ifEmpty { setOf(shown.path) },
            onChoose = { chosen ->
                val parts = open.withoutLeft(chosen, lit).filter { it is PartKey || it is GroupKey }
                val nets = chosen.filterIsInstance<String>()
                when (val key = chosen.firstOrNull()) {
                    null -> sights[shown.path].choose(emptySet(), emptyList())
                    is UuidPath if parts.isEmpty() -> sights.path = key
                    WholeDesign -> open.schematic.hierarchy.places.firstOrNull()?.let { sights.path = it.path }
                    is PartGroup if parts.isEmpty() -> turned = if (key in turned) turned - key else turned + key
                    else -> if (parts.isEmpty()) sights.chooseNets(open, nets.toSet()) else sights.chooseRows(open, parts)
                }
            },
            onRename = tools.rows::name,
            menu = { key -> if (key is PartKey) tools.menus.onPart(open, key) else emptyList() },
            onOpen = { key, isOpen -> turned = if (isOpen == (key is UuidPath || key == WholeDesign)) turned - key else turned + key },
            ordered = false,
            letters = false,
            onLight = { onLight(open.partsOf(it)) },
        )
    }
}

/** The parts that a [row] stands for: itself, or those of a group that someone made. */
private fun OpenSchematic.partsOf(row: Any?): Set<PartKey> = when (row) {
    is PartKey -> setOf(row)
    is GroupKey -> wholeGroup(row).let { all -> parts[row.sheet].orEmpty().map { it.key }.filterTo(HashSet()) { it.item in all } }
    else -> emptySet()
}

/** The rows of those of the [items] on the sheet at [path] that are groups or parts. */
private fun OpenSchematic.rowsOf(path: UuidPath, items: Set<Int>): Set<Any> {
    if (items.isEmpty()) return emptySet()
    val found = LinkedHashSet<Any>()
    fun look(groups: List<SheetGroup>): Unit = groups.forEach {
        if (it.key.item in items) found += it.key
        look(it.groups)
    }
    look(groups[path].orEmpty())
    return parts[path].orEmpty().map { it.key }.filterTo(found) { it.item in items }
}

/**
 * The rows that are [chosen] now, where those [before] were. A group is lit with all its parts, so where one row alone was taken out, a
 * group leaves with its parts, and a part with the groups that it is in.
 */
internal fun OpenSchematic.withoutLeft(chosen: Set<Any>, before: Set<Any>): Set<Any> {
    val left = (before - chosen).singleOrNull()?.takeIf { before.size > 2 && chosen.size == before.size - 1 } ?: return chosen
    return when (left) {
        is GroupKey -> wholeGroup(left).let { all -> chosen.filterNotTo(LinkedHashSet()) { it.handle in all } }
        is PartKey -> chosen.filterNotTo(LinkedHashSet()) { it is GroupKey && left.item in wholeGroup(it) }
        else -> chosen
    }
}

private val Any.handle: Int? get() = (this as? PartKey)?.item ?: (this as? GroupKey)?.item

/** Chooses the parts and groups that [rows] stand for, all of one sheet: that of the last of them. */
private fun SheetSights.chooseRows(open: OpenSchematic, rows: List<Any>) {
    val sheet = rows.last().let { (it as? PartKey)?.sheet ?: (it as GroupKey).sheet }
    path = sheet
    val items = rows.flatMapTo(LinkedHashSet()) { row ->
        when (row) {
            is PartKey if row.sheet == sheet -> setOf(row.item)
            is GroupKey if row.sheet == sheet -> open.wholeGroup(row)
            else -> emptySet()
        }
    }
    this[sheet].choose(items, open.parts[sheet].orEmpty())
}

/** Chooses what is drawn of the nets [names] on the sheet in the view, or on the first sheet that has any of them. */
internal fun SheetSights.chooseNets(open: OpenSchematic, names: Set<String>) {
    val places = open.schematic.hierarchy.places.map { it.path }
    val here = shown?.view?.path
    val sheet = (listOfNotNull(here) + places).distinct().firstOrNull { open.drawnOf(it, names).isNotEmpty() } ?: here ?: return
    path = sheet
    this[sheet].chooseNets(names, open.drawnOf(sheet, names))
}

/** The row at the top, under which all sheets are. */
private object WholeDesign

/** Which rows are [turned] the other way than they began, and whether the many parts of one type stand in one row. */
internal class Folding(val turned: Set<Any>, val isByType: Boolean)

private fun OpenSchematic.rowsUnder(title: String, folding: Folding, problems: Map<UuidPath, Int>): List<TreeItem<Any>> {
    val isOpen = WholeDesign !in folding.turned
    val row = TreeItem<Any>(WholeDesign, title, icon = DittoIcons.AccountTree, open = isOpen)
    return listOf(row) + if (isOpen) sheetRows(folding, problems) else emptyList()
}

private fun OpenSchematic.sheetRows(folding: Folding, problems: Map<UuidPath, Int>): List<TreeItem<Any>> {
    val turned = folding.turned
    val unfolded = inTree(schematic.hierarchy.places).filter { place -> place.upward.drop(1).none { it.path in turned } }
    return unfolded.flatMap { place ->
        val level = place.upward.count()
        val isOpen = place.path !in turned
        val about = problems[place.path]?.let { if (it == 1) "1 problem" else "$it problems" } ?: "page ${place.page}"
        val row = TreeItem<Any>(place.path, place.name, level, DittoIcons.Description, detail = about, open = isOpen)
        if (!isOpen) return@flatMap listOf(row)
        val groups = groups[place.path].orEmpty()
        val grouped = groups.flatMapTo(HashSet()) { it.all }
        val single = parts[place.path].orEmpty().filter { it !in grouped }
        listOf(row) + groups.flatMap { groupRows(it, level + 1, turned) } + partRows(place.path, single, level + 1, folding)
    }
}

/** The row of a [group] that someone made and, where it is open, those of what is in it. */
internal fun groupRows(group: SheetGroup, level: Int, turned: Set<Any>): List<TreeItem<Any>> {
    val isOpen = group.key in turned
    val row = TreeItem<Any>(group.key, group.title, level, SheetIcons.Group, detail = group.all.size.toString(), open = isOpen)
    if (!isOpen) return listOf(row)
    return listOf(row) + group.groups.flatMap { groupRows(it, level + 1, turned) } + group.parts.map { it.row(level + 1) }
}

/** A row for each of the [parts], those of a type that has many in a row of their own, after the others, where the [folding] says so. */
internal fun partRows(sheet: UuidPath, parts: List<SheetPart>, level: Int, folding: Folding): List<TreeItem<Any>> {
    if (!folding.isByType) return parts.map { it.row(level) }
    val many = parts.groupBy { KINDS[it.reference.takeWhile(Char::isLetter)] }.filter { it.key != null && it.value.size >= MANY }
    val grouped = many.values.flatten().toSet()
    return parts.filter { it !in grouped }.map { it.row(level) } + many.flatMap { (kind, those) ->
        val key = PartGroup(sheet, kind.orEmpty())
        val isOpen = key in folding.turned
        val row = TreeItem<Any>(key, key.kind, level, SheetIcons.Part, detail = those.size.toString(), open = isOpen)
        listOf(row) + if (isOpen) those.map { it.row(level + 1) } else emptyList()
    }
}

private fun OpenSchematic.rowsFor(wanted: String): List<TreeItem<Any>> {
    val places = schematic.hierarchy.places.filter { it.name.contains(wanted, ignoreCase = true) }
    val nets = netNames.filter { it.contains(wanted, ignoreCase = true) }
    return places.map { TreeItem<Any>(it.path, it.name, icon = DittoIcons.Description, detail = "page ${it.page}") } +
        parts.values.flatten().filter { it.isFoundBy(wanted) }.map { it.row(0) } +
        nets.map { TreeItem<Any>(it, it.removePrefix("/"), detail = "net") }
}

private fun SheetPart.row(level: Int) = TreeItem<Any>(key, reference, level, SheetIcons.Part, detail = value)

private fun SheetPart.isFoundBy(wanted: String) = reference.contains(wanted, ignoreCase = true) || value.contains(wanted, ignoreCase = true)

/** Each sheet followed by those on it, which keep the order of their pages. */
private fun inTree(places: List<SheetPlace>): List<SheetPlace> {
    val inside = places.groupBy { it.parent?.path }
    fun below(path: UuidPath?): List<SheetPlace> = inside[path].orEmpty().flatMap { listOf(it) + below(it.path) }
    return below(null)
}

/** From how many parts of a kind on these get a row of their own. */
private const val MANY = 4

private val KINDS = mapOf(
    "C" to "Capacitors",
    "R" to "Resistors",
    "L" to "Inductors",
    "D" to "Diodes",
    "Q" to "Transistors",
    "TP" to "Test points",
)
