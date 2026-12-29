package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.checks.FootprintLibraries
import dittotrace.board.edited
import dittotrace.board.sync.BoardUpdate
import dittotrace.board.sync.BoardUpdateOptions
import dittotrace.board.sync.ChangeId
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Lookup
import dittotrace.model.UuidPath
import dittotrace.model.compareNatural
import dittotrace.netlist.Netlist
import dittotrace.netlist.NetlistPart
import dittotrace.netlist.NetlistSource
import dittotrace.netlist.NetlistUse
import dittotrace.netlist.netlist
import dittotrace.project.scopeOf
import dittotrace.project.updated
import dittotrace.schematic.Schematic
import dittotrace.schematic.connectivity.Connectivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The parts of the schematic of [document] that the board in the view does not have yet, and how they come onto it. */
internal class WaitingParts(private val document: DesignDocument) {
    /** What boards are made from as the schematic is now, worked out once for each state of it. */
    private class Sheets(val schematic: Schematic) {
        val source = NetlistSource(schematic, Connectivity(ComputerClock).update(schematic), ComputerClock)
        val netlist: Netlist by lazy { source.netlist(NetlistUse.BOARD) }
    }

    private var known: Sheets? = null

    /** The parts that are not on the board, in the order of their names. */
    var waiting: List<NetlistPart> by mutableStateOf(emptyList())
        private set

    /** Keeps [waiting] as the design is. */
    @Composable
    fun KeptUp() {
        document.shelf.Kept()
        val open = document.openBoard
        LaunchedEffect(document.project, open) { if (open != null) look(open) }
    }

    suspend fun look(open: OpenBoard) {
        val leftOut = document.board?.let { document.project.scopeOf(it).leftOut }.orEmpty()
        waiting = withContext(Dispatchers.Default) {
            val source = sourceNow() ?: return@withContext emptyList()
            val onBoard = open.view.board.all<Footprint>().mapTo(HashSet()) { it.origin.path }
            source.netlist.parts
                .filter { part -> !part.attributes.isExcludedFromBoard && part.paths.none { it in onBoard || it in leftOut } }
                .sortedWith { a, b -> compareNatural(a.reference, b.reference) }
        }
    }

    /** What boards are made from, or null for a design without a schematic. */
    fun source(): NetlistSource? = sourceNow()?.source

    private fun sourceNow(): Sheets? {
        val schematic = document.project.loadSchematic() ?: return null
        return known?.takeIf { it.schematic === schematic } ?: Sheets(schematic).also { known = it }
    }

    /** The parts that no footprint was chosen for, though they belong on a board. */
    fun lacking(): List<NetlistPart> =
        sourceNow()?.netlist?.parts.orEmpty().filter { it.footprint.isEmpty() && !it.attributes.isExcludedFromBoard }

    /** The part called [reference] as the schematic has it now. */
    fun now(reference: String): NetlistPart? = sourceNow()?.netlist?.parts?.find { it.reference == reference }

    /** Has [parts] hang on the pointer until a press puts them on the board. */
    fun take(parts: List<NetlistPart>) {
        val choice = document.tools.choice
        choice.putBack()
        document.tools.putAway()
        val update = withNew(parts) ?: return
        val added = update.added.mapNotNull(update.board.handles::get)
        when {
            added.isNotEmpty() -> hang(update.board, added, parts)
            parts.any {
                it.footprint.isEmpty()
            } -> document.footprintQuestion.ask(parts.filter { it.footprint.isEmpty() }, isPlacing = true)
            else -> choice.refusal = refusalOf(parts)
        }
    }

    /** The board with [parts] on it, wherever there is room for them. */
    private fun withNew(parts: List<NetlistPart>): BoardUpdate? {
        val board = document.board ?: return null
        val source = sourceNow() ?: return null
        val footprints = document.shelf.all.footprints
        val paths = parts.mapTo(HashSet()) { "${it.sheet + it.id}" }
        val libraries = FootprintLibraries { id -> footprints[id]?.let { Lookup.Found(it) } ?: Lookup.NoItem }
        return document.project.updated(source.source, libraries, ONLY_NEW, listOf(board)) { _, change ->
            change.kind == ChangeId.Kind.ADD_PART && change.of in paths
        }.values.singleOrNull()
    }

    private fun refusalOf(parts: List<NetlistPart>): String {
        val part = parts.singleOrNull() ?: return "Their footprints aren\u2019t in a library"
        return "The footprint of ${part.reference} isn\u2019t in a library"
    }

    /** Hangs the parts at the handles [added] of [board] on the pointer, from the middle of the view. */
    private fun hang(board: Board, added: List<Int>, parts: List<NetlistPart>) {
        val middle = document.sight.eye?.run { Point((x * units).roundToInt(), (y * units).roundToInt()) } ?: return
        val view = document.openBoard?.rules?.after(board)?.facts?.view ?: return
        val name = "Place ${parts.singleOrNull()?.reference ?: many(added.size, "part")}"
        val choice = document.tools.choice
        choice.keep(name, board.inRows(added, middle) { view[ItemKey(it)]?.box ?: Box.EMPTY })
        choice.choose(added.toSet())
        choice.takeNew(name, middle)
    }

    private companion object {
        val ONLY_NEW = BoardUpdateOptions(exchangesFootprints = false, updatesFields = false)
    }
}

/** The paths by which a board knows the units of this part. */
private val NetlistPart.paths: List<UuidPath> get() = (otherIds + id).map { sheet + it }

/** This with the [parts] beside each other in rows around [middle]. One alone is right there. */
internal fun Board.inRows(parts: List<Int>, middle: Point, boxOf: (Int) -> Box): Board = edited {
    val placed = parts.mapNotNull { handle -> (get(handle) as? Footprint)?.let { handle to it } }
    val boxes = placed.map { (handle, _) -> boxOf(handle).inflated(APART) }
    val wide = sqrt(boxes.sumOf { it.width.toDouble() * it.height }).coerceAtLeast(boxes.maxOf { it.width }.toDouble()).toInt()
    var x = 0
    var y = 0
    var tall = 0
    for ((i, one) in placed.withIndex()) {
        val (handle, part) = one
        val box = boxes[i]
        if (x > 0 && x + box.width > wide) {
            x = 0
            y += tall
            tall = 0
        }
        val at = if (placed.size ==
            1
        ) {
            middle
        } else {
            Point(middle.x - wide / 2 + x + (part.at.x - box.left), middle.y - wide / 2 + y + (part.at.y - box.top))
        }
        set(handle, part.copy(transform = part.transform.copy(offset = at)))
        x += box.width.toInt()
        tall = maxOf(tall, box.height.toInt())
    }
}

/** How much is free around each of several parts that are put beside each other. */
private const val APART = 1_000_000

/** A row of the parts to place: a kind of them, or one by its name. */
internal sealed interface PlaceRow {
    data class Kind(val kind: PartKind) : PlaceRow

    data class One(val reference: String) : PlaceRow
}

/** The rows for [parts], the kinds with how many there are, and those of them that are [unfolded] or are searched for with what is in them. */
internal fun placeRows(parts: List<NetlistPart>, search: String, unfolded: Set<PartKind>): List<TreeItem<PlaceRow>> = parts
    .filter { it.reference.contains(search, ignoreCase = true) || it.value.contains(search, ignoreCase = true) }
    .groupBy { PartKind.of(it.reference) }.entries.sortedBy { it.key }.flatMap { (kind, members) ->
        val isOpen = kind in unfolded || search.isNotEmpty()
        val group = TreeItem<PlaceRow>(PlaceRow.Kind(kind), kind.title, detail = "${members.size}", open = isOpen, icon = PartIcons.Part)
        listOf(group) + if (isOpen) {
            members.map { TreeItem(PlaceRow.One(it.reference), it.reference, 1, detail = it.value, icon = PartIcons.Part) }
        } else {
            emptyList()
        }
    }

/** The parts of the schematic that wait to be placed. A press on one takes it in the hand. */
@Composable
internal fun StillToPlace(parts: WaitingParts) {
    var search by remember { mutableStateOf("") }
    var unfolded by remember { mutableStateOf(emptySet<PartKind>()) }
    var taken by remember { mutableStateOf<PlaceRow?>(null) }
    SearchField(search, { search = it }, "Filter parts")
    val rows = remember(parts.waiting, search, unfolded) { placeRows(parts.waiting, search.trim(), unfolded) }
    if (rows.isEmpty()) return EmptyState("No part found")
    fun of(row: PlaceRow) = when (row) {
        is PlaceRow.One -> parts.waiting.filter { it.reference == row.reference }
        is PlaceRow.Kind -> parts.waiting.filter { PartKind.of(it.reference) == row.kind }
    }

    fun open(kind: PartKind) {
        unfolded = if (kind in unfolded) unfolded - kind else unfolded + kind
    }
    Tree(
        items = rows,
        chosen = setOfNotNull(taken),
        onChoose = { chosen ->
            val row = chosen.lastOrNull()
            taken = row as? PlaceRow.One
            when (row) {
                is PlaceRow.One -> parts.take(of(row))
                is PlaceRow.Kind -> open(row.kind)
                null -> Unit
            }
        },
        onOpen = { row, _ -> if (row is PlaceRow.Kind) open(row.kind) },
        ordered = false,
        menu = { row ->
            val all = of(row)
            listOf(
                MenuItem(
                    if (all.size ==
                        1
                    ) {
                        "Place ${all.single().reference}"
                    } else {
                        "Place all ${all.size}"
                    },
                    TraceIcons.Move,
                ) { parts.take(all) },
            )
        },
        letters = false,
    )
}
