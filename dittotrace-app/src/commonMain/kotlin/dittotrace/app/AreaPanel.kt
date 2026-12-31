package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Drop
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.Kind
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.Nets
import dittotrace.board.Zone
import dittotrace.board.ZoneJoin
import dittotrace.board.ZoneStyle
import dittotrace.board.edited
import dittotrace.board.editing.ChangeItems
import dittotrace.geometry.Box
import dittotrace.geometry.squaredDistanceTo
import dittotrace.model.Layer
import dittotrace.model.LayerSet
import dittotrace.model.compareNatural
import dittotrace.painting.copperLayers
import kotlin.math.roundToLong

/** The copper areas of the board of [document], and the one that is chosen. */
internal class AreaEdits(private val document: DesignDocument) {
    private val board: Board? get() = document.openBoard?.view?.board

    /** The one area that is chosen, with its handle, or null. */
    val area: Pair<Int, Zone>?
        get() {
            val handle = document.tools.choice.items.singleOrNull() ?: return null
            return (board?.items?.find(handle) as? Zone)?.takeIf { it.isPoured }?.let { handle to it }
        }

    /** The areas that share a layer with the chosen one, the one that wins where they overlap first. */
    val order: List<Pair<Int, Zone>>
        get() {
            val chosen = area?.second ?: return emptyList()
            val found = ArrayList<Pair<Int, Zone>>()
            board?.items?.forEach { handle, item ->
                if (item is Zone && item.isPoured && item.layers.intersects(chosen.layers)) found += handle to item
            }
            return found.sortedByDescending { it.second.priority }
        }

    fun change(name: String, change: (Zone) -> Zone) {
        val (handle, area) = area ?: return
        document.tools.choice.edit(ChangeItems(mapOf(ItemKey(handle) to change(area)), name))
    }

    fun style(name: String, change: (ZoneStyle) -> ZoneStyle) = change(name) { it.withStyle(change(it.style)) }

    /** Has the areas win over each other in the order of [handles]. */
    fun putInOrder(handles: List<Int>) {
        val board = board ?: return
        val places = handles.withIndex().associate { (i, handle) -> handle to handles.lastIndex - i }
        val after = board.edited {
            for ((handle, priority) in places) (get(handle) as? Zone)?.let { set(handle, it.copy(priority = priority)) }
        }
        document.tools.choice.keep("Put areas in order", after)
    }

    /** What an area is called: its own name, or its net and where it is. */
    fun nameOf(area: Zone): String {
        val box = area.outline?.outline?.box
        return if (area.name.isEmpty() && box != null) listOfNotNull(netOf(area), placeOf(box)).joinToString(", ") else area.name
    }

    private fun placeOf(box: Box): String? {
        val view = document.openBoard?.view ?: return null
        if (box.width >= view.box.width * MOST && box.height >= view.box.height * MOST) return "whole board"
        return view.board.all<Footprint>().minByOrNull { it.at.squaredDistanceTo(box.center) }?.let { "by ${it.reference}" }
    }

    fun netOf(area: Zone): String = board?.nets?.name(area.net)?.removePrefix("/")?.ifEmpty { null } ?: "No net"

    private companion object {
        /** How much of the board an area covers that is said to be on all of it. */
        const val MOST = 0.8
    }
}

/** Whether copper is poured into it, and it is not the drop at a pad or via. */
internal val Zone.isPoured get() = rule == null && teardrop == null

/** The areas in the order in which they win. A row is dragged to another place in it. */
@Composable
internal fun AreaOrder(document: DesignDocument) {
    val edits = document.tools.areas
    val chosen = edits.area?.first
    ItemList(
        edits.order.map { (handle, area) ->
            ListItem(handle, edits.nameOf(area), icon = ToolIcons.Area, about = layersInWords(area.layers))
        },
        chosen,
        { document.tools.choice.choose(setOfNotNull(it)) },
        onMove = { handle, to -> edits.putInOrder(edits.order.map { it.first }.moved(handle, to)) },
    )
}

private fun List<Int>.moved(handle: Int, to: Drop<Int>): List<Int> {
    val others = this - handle
    val at = others.indexOf(to.at) + if (to.where == Drop.Where.After) 1 else 0
    return others.take(at) + handle + others.drop(at)
}

private fun layersInWords(layers: LayerSet): String {
    val copper = (layers and LayerSet.ALL_COPPER).toList()
    return copper.singleOrNull()?.let(::nameOf) ?: many(copper.size, "layer")
}

/** What the chosen area is like. */
@Composable
internal fun AreaPanel(area: Zone, document: DesignDocument) {
    val edits = document.tools.areas
    val board = document.openBoard?.view?.board ?: return
    val style = area.style
    PropertyRows {
        PropertyRow("Net") {
            SelectField(netsOf(board), area.net, { net -> edits.change("Change net") { it.copy(net = net) } }, "Net", Modifier.weight(1f))
        }
        PropertyRow("Layers") {
            SelectField(
                layersFor(area, board),
                area.layers,
                { layers -> edits.change("Change layers") { it.on(layers) } },
                "Layers",
                Modifier.weight(1f),
            )
        }
        PropertyRow("Clearance") {
            RuleLength("Clearance", style.clearance, null, least = 0) { length ->
                edits.style("Change clearance") { it.copy(clearance = length) }
            }
        }
        PropertyRow("Thinnest") {
            RuleLength("Thinnest", style.minWidth, null) { length -> edits.style("Change thinnest copper") { it.copy(minWidth = length) } }
        }
        PropertyRow("Fill") {
            PanelChoice(
                listOf(Choice(ZoneStyle.Mode.SOLID, "Solid"), Choice(ZoneStyle.Mode.HATCH, "Hatched")),
                style.mode,
                { mode -> edits.style("Change fill") { it.copy(mode = mode) } },
            )
        }
        Joins(style, edits)
        SwitchRow("Locked", area.isLocked, { document.tools.edits.lock(it) })
    }
}

/** How pads are joined to the area, and what becomes of copper that joins nothing. */
@Composable
private fun Joins(style: ZoneStyle, edits: AreaEdits) {
    PropertyRow("Pads") {
        PanelChoice(PAD_JOINS, style.padJoin, { join -> edits.style("Change pads") { it.copy(padJoin = join) } })
    }
    if (style.padJoin != ZoneJoin.SOLID && style.padJoin != ZoneJoin.NONE) {
        PropertyRow("Spokes") {
            RuleLength("Spokes, wide", style.spokeWidth, null) { width -> edits.style("Change spokes") { it.copy(spokeWidth = width) } }
            RuleLength("Spokes, gap", style.thermalGap, null) { gap -> edits.style("Change spokes") { it.copy(thermalGap = gap) } }
        }
    }
    if (style.mode == ZoneStyle.Mode.HATCH) {
        PropertyRow("Lines") {
            RuleLength("Lines, wide", style.hatch.width, null) { width ->
                edits.style("Change lines") { it.copy(hatch = it.hatch.copy(width = width)) }
            }
            RuleLength("Lines, gap", style.hatch.gap, null) { gap ->
                edits.style("Change lines") { it.copy(hatch = it.hatch.copy(gap = gap)) }
            }
        }
    }
    PropertyRow("Islands") {
        SelectField(
            ISLANDS,
            style.islands,
            { islands -> edits.style("Change islands") { it.copy(islands = islands) } },
            "Islands",
            Modifier.weight(1f),
        )
    }
    if (style.islands == ZoneStyle.Islands.REMOVE_SMALL) {
        PropertyRow("Below") {
            NumberField(
                style.minIslandArea / SQUARE_MILLIMETRE,
                { area ->
                    if (area >
                        0
                    ) {
                        edits.style("Change islands") { it.copy(minIslandArea = (area * SQUARE_MILLIMETRE).roundToLong()) }
                    }
                },
                "Islands below",
                Modifier.weight(1f),
                unit = Measure("mm²", Kind.Other),
                step = 1.0,
            )
        }
    }
}

private const val SQUARE_MILLIMETRE = 1e12

private fun netsOf(board: Board): List<Option<Int>> = listOf(Option(Nets.NONE, "No net")) +
    board.nets.table.handles.map { it to board.nets.name(it).removePrefix("/") }.filter { it.first != Nets.NONE }
        .sortedWith { a, b -> compareNatural(a.second, b.second) }.map { (net, name) -> Option(net, name) }

/** Each copper layer, all of them, and what the area is on now where that is something else. */
private fun layersFor(area: Zone, board: Board): List<Option<LayerSet>> {
    val copper: List<Layer> = copperLayers(board.layers.copperCount)
    val all = LayerSet.of(copper)
    val options = copper.map { Option(LayerSet.of(it), nameOf(it)) } + Option(all, "All copper layers")
    return if (options.any { it.value == area.layers }) options else options + Option(area.layers, layersInWords(area.layers))
}

private fun Zone.on(layers: LayerSet): Zone = copy(layers = layers, fills = fills.filterKeys { it in layers })

/** The ways that pads are joined to an area. */
internal val PAD_JOINS = listOf(Choice(ZoneJoin.SPOKES, "Spokes"), Choice(ZoneJoin.SOLID, "Solid"), Choice(ZoneJoin.NONE, "Apart"))

/** What becomes of copper in an area that joins nothing. */
internal val ISLANDS = listOf(
    Option(ZoneStyle.Islands.REMOVE, "Remove all"),
    Option(ZoneStyle.Islands.REMOVE_SMALL, "Remove small ones"),
    Option(ZoneStyle.Islands.KEEP, "Keep"),
)
