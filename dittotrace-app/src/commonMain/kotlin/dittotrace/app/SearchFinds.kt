package dittotrace.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.FloatingMenu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.editormodule.host.HostDocuments
import dittotrace.board.editing.Alike
import dittotrace.model.compareNatural
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult

/** What the search finds in the design in front beside its commands: parts, nets and groups of nets, and tools by what others call them. */
internal fun designFinds(state: HostDocuments): List<SearchResult> {
    val design = state.front as? DesignDocument ?: return partsFound(state)
    return partsFound(state) + netsFound(design) + entriesFound(design) + usualTerms(design)
}

/**
 * What the menus and tools of the side of [design] in front can do now. What has keys of its own is left out, as the search knows all
 * actions already.
 */
internal fun entriesFound(design: DesignDocument): List<SearchResult> {
    val onSheet = design.side == DesignDocument.Side.SCHEMATIC
    if (!onSheet && design.openBoard == null) return emptyList()
    val menus = if (onSheet) design.sheetTools.menus.overView() else design.tools.menus.overView()
    val view = FloatingMenu("View", DittoIcons.Visibility) { if (onSheet) sheetViewMenu(design) else viewMenu(design) }
    val bar = (if (onSheet) design.sheetTools.bar() else design.tools.bar()).flatten().flatMap { it.family.ifEmpty { listOf(it) } }
    val tools = bar.filter { it.enabled && it.keys.isEmpty() && it.name != SELECT }.map { tool ->
        SearchResult(tool.name, "", SearchKind.COMMAND, tool.icon, what = "Tool", leads = false) { tool.onPick() }
    }
    val entries = (menus + view).flatMap { menu -> menu.entries().flatMap { it.found(menu.icon, menu.name) } }
    val actions = design.keyActions.map { it.title } + design.commands().map { it.label }
    return (tools + entries).distinctBy { it.title }.filter { it.title !in actions }
}

private fun MenuEntry.found(icon: ImageVector, menu: String): List<SearchResult> {
    if (this !is MenuItem || !enabled || keys.isNotEmpty()) return emptyList()
    submenu?.let { more -> return more().flatMap { it.found(this.icon ?: icon, "$menu, $text") } }
    return listOf(SearchResult(text, menu, SearchKind.COMMAND, this.icon ?: icon, leads = false, run = onClick))
}

private const val SELECT = "Select"

/** The nets of [design], and those together whose names differ only at their end. */
internal fun netsFound(design: DesignDocument): List<SearchResult> {
    val nets = design.netsInFront()
    val left = design.openBoard?.netsIfKnown?.nets?.associate { it.name to it.missing }.orEmpty()
    val groups = nets.groupBy(Alike::groupOfNet).filterValues { it.size > 1 }.flatMap { (start, members) ->
        val name = start.removePrefix("/").trimEnd('_', '-')
        val together = "${members.size} nets"
        listOf(
            SearchResult(name, together, SearchKind.ENTITY, TraceIcons.Net, verb = "select", what = "Net group") {
                design.chooseNets(members)
            },
            SearchResult("Select all $together of $name", "", SearchKind.COMMAND, TraceIcons.Net, leads = false) {
                design.chooseNets(members)
            },
        )
    }
    val single = nets.map { name ->
        val lines = left[name]?.takeIf { it > 0 }?.let { "${many(it, "line")} left to route" }.orEmpty()
        SearchResult(name.removePrefix("/"), lines, SearchKind.ENTITY, TraceIcons.Tracks, verb = "select", what = "Net", leads = false) {
            design.chooseNets(listOf(name))
        }
    }
    return groups + single
}

/** The names of the nets on the board in front, or of those on the sheets where these are. */
private fun DesignDocument.netsInFront(): List<String> {
    val onBoard = openBoard?.view?.board?.nets?.takeIf { side != DesignDocument.Side.SCHEMATIC }
    val names = onBoard?.run { buildList { table.forEach { _, net -> add(net.name) } } } ?: sheets.nets?.netNames.orEmpty()
    return names.filter { it.isNotEmpty() && !it.startsWith("unconnected-") }.distinct().sortedWith(::compareNatural)
}

/** Chooses the nets with these [names] on the board, or on the sheets where these are in front. */
internal fun DesignDocument.chooseNets(names: List<String>) {
    val board = openBoard?.view?.board?.takeIf { side != DesignDocument.Side.SCHEMATIC }
    if (board != null) {
        val wanted = names.toSet()
        side = DesignDocument.Side.BOARD
        tools.choice.choose(emptySet())
        tools.choice.nets = wanted.mapNotNullTo(HashSet(), board.nets::find)
    } else {
        sheets.nets?.let { sheets.chooseNets(it, names.toSet()) }
    }
    context?.show(this)
}

/** Tools and pages under the names that other programs give them. */
internal fun usualTerms(design: DesignDocument): List<SearchResult> {
    fun tool(kind: PutKind, vararg terms: String) = terms.map { term ->
        SearchResult("${kind.title}, $term", "", SearchKind.COMMAND, kind.icon) {
            design.side = DesignDocument.Side.BOARD
            design.context?.show(design)
            design.tools.take(kind)
        }
    }

    fun page(page: RulesPage, vararg terms: String) = terms.map { term ->
        SearchResult("${page.title}, $term", "", SearchKind.COMMAND, page.icon(), what = "Rules") { design.showRules(page) }
    }

    fun setup(page: SetupPage, vararg terms: String) = terms.map { term ->
        SearchResult("${page.title}, $term", "", SearchKind.COMMAND, page.icon(), what = "Board setup") { design.setup.show(page) }
    }

    val onBoard = if (design.openBoard == null) {
        emptyList()
    } else {
        tool(PutKind.LASER_VIA, "microvia") + tool(PutKind.VIA, "plated through hole") + tool(PutKind.VIA_STACK, "blind and buried via") +
            tool(PutKind.COPPER, "zone", "copper pour", "polygon") + tool(PutKind.KEEP_OUT, "rule area", "restricted area") +
            tool(PutKind.STITCHES, "via stitching", "via fence")
    }
    val pages = setup(SetupPage.STACK, "stackup") + setup(SetupPage.FINISH, "via tenting") + setup(SetupPage.DEFAULTS, "thermal relief") +
        page(RulesPage.COPPER, "smallest sizes") + page(RulesPage.NET_GROUPS, "net classes") +
        page(RulesPage.CHECKS, "DRC and ERC", "checks for microvias")
    val parts = listOf("parts table", "bill of materials").map { term ->
        SearchResult("All parts, $term", "", SearchKind.COMMAND, PartIcons.Table) { design.showParts() }
    }
    return onBoard + pages + parts
}
