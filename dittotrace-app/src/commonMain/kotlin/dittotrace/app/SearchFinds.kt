package dittotrace.app

import com.isycat.editormodule.host.HostDocuments
import dittotrace.board.editing.Alike
import dittotrace.model.compareNatural
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult

/** What the search finds in the design in front beside its commands: parts, nets and groups of nets, and tools by what others call them. */
internal fun designFinds(state: HostDocuments): List<SearchResult> {
    val design = state.front as? DesignDocument ?: return partsFound(state)
    return partsFound(state) + netsFound(design) + usualTerms(design)
}

/** The nets of [design], and those together whose names differ only at their end. */
internal fun netsFound(design: DesignDocument): List<SearchResult> {
    val nets = design.netsInFront()
    val left = design.openBoard?.netsIfKnown?.nets?.associate { it.name to it.missing }.orEmpty()
    val groups = nets.groupBy(Alike::groupOfNet).filterValues { it.size > 1 }.flatMap { (start, members) ->
        val name = start.removePrefix("/").trimEnd('_', '-')
        val together = "${members.size} nets"
        listOf(
            SearchResult(name, together, SearchKind.ENTITY, TraceIcons.Net, verb = "choose", what = "Net group") {
                design.chooseNets(members)
            },
            SearchResult("Choose all $together of $name", "", SearchKind.COMMAND, TraceIcons.Net, leads = false) {
                design.chooseNets(members)
            },
        )
    }
    val single = nets.map { name ->
        val lines = left[name]?.takeIf { it > 0 }?.let { "${many(it, "line")} left to route" }.orEmpty()
        SearchResult(name.removePrefix("/"), lines, SearchKind.ENTITY, TraceIcons.Tracks, verb = "choose", what = "Net", leads = false) {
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

    val onBoard = if (design.openBoard == null) {
        emptyList()
    } else {
        tool(PutKind.LASER_VIA, "microvia") + tool(PutKind.VIA, "plated through hole") + tool(PutKind.VIA_STACK, "blind and buried via") +
            tool(PutKind.COPPER, "zone", "copper pour", "polygon") + tool(PutKind.KEEP_OUT, "rule area", "restricted area") +
            tool(PutKind.STITCHES, "via stitching", "via fence")
    }
    val pages = page(RulesPage.LAYERS, "stackup", "smallest sizes") + page(RulesPage.NET_GROUPS, "net classes") +
        page(RulesPage.CHECKS, "DRC and ERC", "checks for microvias") + page(RulesPage.AREAS, "thermal relief", "via tenting")
    return onBoard + pages
}
