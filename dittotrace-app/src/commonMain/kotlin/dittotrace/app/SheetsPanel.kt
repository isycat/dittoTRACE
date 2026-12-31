package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.geometry.Point
import dittotrace.model.UuidPath
import dittotrace.schematic.SheetPlace

/** The parts of one [kind] on a sheet, which stand in a row of their own. */
internal data class PartGroup(val sheet: UuidPath, val kind: String)

/** All sheets with their parts under the [title] of the design, and what is found by a search. */
@Composable
internal fun Sheets(title: String, open: OpenSchematic, tools: SheetTools, shown: SheetPlace, problems: SheetProblems) {
    val sights = tools.sights
    var search by remember { mutableStateOf("") }
    // Sheets begin unfolded and groups of parts folded: this holds those that are the other way round.
    var turned by remember { mutableStateOf(emptySet<Any>()) }
    SearchField(search, { search = it }, "Find a part, net or sheet")
    val wanted = search.trim()
    val counts = remember(problems.found, problems.isOn) {
        problems.found.takeIf { problems.isOn }.orEmpty().groupingBy { it.sheet }.eachCount()
    }
    val items = remember(open, title, wanted, turned, counts) {
        if (wanted.isEmpty()) open.rowsUnder(title, turned, counts) else open.rowsFor(wanted)
    }
    Box(Modifier.escapeLeaves(sights[shown.path].chosen.isNotEmpty()) { sights[shown.path].choose(emptySet(), emptyList()) }) {
        Tree(
            items = items,
            chosen = open.partsIn(shown.path, sights[shown.path].chosen).ifEmpty { setOf(shown.path) },
            onChoose = { chosen ->
                val parts = chosen.filterIsInstance<PartKey>()
                val nets = chosen.filterIsInstance<String>()
                when (val key = chosen.firstOrNull()) {
                    null -> sights[shown.path].choose(emptySet(), emptyList())
                    is UuidPath if parts.isEmpty() -> sights.path = key
                    WholeDesign -> open.schematic.hierarchy.places.firstOrNull()?.let { sights.path = it.path }
                    is PartGroup if parts.isEmpty() -> turned = if (key in turned) turned - key else turned + key
                    else -> if (parts.isEmpty()) sights.chooseNets(open, nets.toSet()) else sights.chooseParts(open, parts)
                }
            },
            onRename = tools.rows::name,
            menu = { key -> if (key is PartKey && key.sheet == shown.path) tools.menus.onChosen(Point.ZERO) else emptyList() },
            onOpen = { key, isOpen -> turned = if (isOpen == (key is UuidPath || key == WholeDesign)) turned - key else turned + key },
            ordered = false,
            letters = false,
        )
    }
}

/** The rows of those of the [items] on the sheet at [path] that are parts. */
private fun OpenSchematic.partsIn(path: UuidPath, items: Set<Int>): Set<Any> =
    if (items.isEmpty()) emptySet() else parts[path].orEmpty().map { it.key }.filterTo(LinkedHashSet()) { it.item in items }

/** Chooses [parts], all of one sheet: that of the last of them. */
private fun SheetSights.chooseParts(open: OpenSchematic, parts: List<PartKey>) {
    val sheet = parts.last().sheet
    path = sheet
    this[sheet].choose(parts.filter { it.sheet == sheet }.mapTo(LinkedHashSet()) { it.item }, open.parts[sheet].orEmpty())
}

/** Chooses what is drawn of the nets [names] on the sheet in the view, or on the first sheet that has any of them. */
internal fun SheetSights.chooseNets(open: OpenSchematic, names: Set<String>) {
    val places = open.schematic.hierarchy.places.map { it.path }
    val here = shown?.view?.path
    val sheet = (listOfNotNull(here) + places).distinct().firstOrNull { open.drawnOf(it, names).isNotEmpty() } ?: here ?: return
    path = sheet
    this[sheet].choose(open.drawnOf(sheet, names), emptyList())
}

/** The row at the top, under which all sheets are. */
private object WholeDesign

private fun OpenSchematic.rowsUnder(title: String, turned: Set<Any>, problems: Map<UuidPath, Int>): List<TreeItem<Any>> {
    val isOpen = WholeDesign !in turned
    val row = TreeItem<Any>(WholeDesign, title, icon = DittoIcons.AccountTree, open = isOpen)
    return listOf(row) + if (isOpen) sheetRows(turned, problems) else emptyList()
}

private fun OpenSchematic.sheetRows(turned: Set<Any>, problems: Map<UuidPath, Int>): List<TreeItem<Any>> {
    val unfolded = inTree(schematic.hierarchy.places).filter { place -> place.upward.drop(1).none { it.path in turned } }
    return unfolded.flatMap { place ->
        val level = place.upward.count()
        val isOpen = place.path !in turned
        val about = problems[place.path]?.let { if (it == 1) "1 problem" else "$it problems" } ?: "page ${place.page}"
        val row = TreeItem<Any>(place.path, place.name, level, DittoIcons.Description, detail = about, open = isOpen)
        listOf(row) + if (isOpen) partRows(place.path, parts[place.path].orEmpty(), level + 1, turned) else emptyList()
    }
}

/** A row for each of the [parts], those of a kind that has many in a row of their own, after the others. */
internal fun partRows(sheet: UuidPath, parts: List<SheetPart>, level: Int, turned: Set<Any>): List<TreeItem<Any>> {
    val many = parts.groupBy { KINDS[it.reference.takeWhile(Char::isLetter)] }.filter { it.key != null && it.value.size >= MANY }
    val grouped = many.values.flatten().toSet()
    return parts.filter { it !in grouped }.map { it.row(level) } + many.flatMap { (kind, those) ->
        val key = PartGroup(sheet, kind.orEmpty())
        val isOpen = key in turned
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
