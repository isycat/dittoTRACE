package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.Group
import dittotrace.board.ItemKey
import dittotrace.board.NetItem
import dittotrace.board.channels.BlockLayout
import dittotrace.board.channels.Channels
import dittotrace.board.checks.FootprintLibraries
import dittotrace.board.edited
import dittotrace.board.editing.MoveItems
import dittotrace.board.editing.PastedReferences
import dittotrace.board.editing.Pasting
import dittotrace.board.editing.TurnItems
import dittotrace.board.editing.grouped
import dittotrace.board.editing.withPasted
import dittotrace.board.rules.BoardFacts
import dittotrace.board.sync.BoardUpdate
import dittotrace.board.sync.BoardUpdateOptions
import dittotrace.board.sync.ChangeId
import dittotrace.board.view.BoardTexts
import dittotrace.board.view.BoardView
import dittotrace.footprint.libraries.forLibrary
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.rotated
import dittotrace.model.LibraryId
import dittotrace.model.Lookup
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.netlist.NetlistSource
import dittotrace.project.updated
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.connectivity.Connectivity
import dittotrace.schematic.editing.PasteItems
import dittotrace.schematic.editing.asFragment
import dittotrace.schematic.editing.grouped
import dittotrace.schematic.view.SheetView
import kotlin.random.Random
import dittotrace.schematic.Group as SheetGroup

/**
 * A design with a block that is new in it.
 *
 * @property open its board, in the design with the schematic that the block is on too
 * @property items the handles of all that came onto the board
 * @property lack why the parts are not laid out as in the block, or null where they are
 */
internal class PlacedBlock(val open: OpenBoard, val items: Set<Int>, val lack: String? = null)

/** Puts blocks on the board that is [open], and their schematics on the [sheet] in the file of that name. */
internal class BlockPlacer(private val open: OpenBoard, private val sheet: String?, private val footprints: Map<LibraryId, Footprint>) {
    /** The design with [block] around [middle], or null where nothing of it can be there. */
    fun with(block: PartBlock, middle: Point, keepsTracks: Boolean, follows: Boolean): PlacedBlock? {
        val source = block.id.takeIf { follows }
        val layout = block.board?.let { if (keepsTracks) it else it.withoutTracks() }
        val sheets = onSheet(block, source)
        val placed = when {
            sheets != null -> laidOut(sheets, block, source, layout)
            layout != null -> pasted(layout, block, source)
            else -> null
        } ?: return null
        val box = placed.items.mapNotNull { placed.open.view[ItemKey(it)]?.box }.fold(Box.EMPTY, Box::merged)
        val move = MoveItems(placed.items, Point(middle.x - box.center.x, middle.y - box.center.y))
        val moved = (move.applyTo(placed.open.view.board) as? Outcome.Done)?.design ?: return placed
        return PlacedBlock(placed.open.with(placed.open.rules.after(moved)), placed.items, placed.lack)
    }

    /** The schematic with that of [block] beside all that is on the sheet, or null where one of them has none. */
    private fun onSheet(block: PartBlock, source: LibraryId?): BlockSheets? {
        val before = open.project.loadSchematic() ?: return null
        val path = sheet ?: before.files.keys.firstOrNull() ?: return null
        val piece = block.schematic?.takeIf { it.files.values.any { file -> file.items.handles.any() } } ?: return null
        val group = Uuid.random()
        val fragment = piece.asFragment().grouped(block.id, group).let { made ->
            made.copy(items = made.items.map { if (it is SheetGroup && it.id == group) it.copy(source = source) else it })
        }
        val there = before.boxOf(path)
        val own = piece.boxOf(null)
        val by = if (there.isEmpty) Point.ZERO else Point(onGrid(there.right - own.left + APART), onGrid(there.top - own.top))
        val after = (PasteItems(path, fragment, by, Uuid.random()).applyTo(before) as? Outcome.Done)?.design ?: return null
        val ids = HashSet<Uuid>()
        val items = after.files.getValue(path).items
        items.changesSince(before.files.getValue(path).items) { handle, old, _ ->
            if (old ==
                null
            ) {
                items.find(handle)?.let { ids += it.id }
            }
        }
        return BlockSheets(after, ids)
    }

    private fun Schematic.boxOf(path: String?): Box {
        val place = hierarchy.places.firstOrNull { path == null || it.file == path } ?: return Box.EMPTY
        val view = SheetView(place.path, ComputerClock)
        view.update(this)
        return view.file.items.handles.fold(Box.EMPTY) { all, handle -> all.merged(view.box(handle)) }
    }

    /** The board with the parts that are new on the [sheets], as they are in [layout] or else in rows. */
    private fun laidOut(sheets: BlockSheets, block: PartBlock, source: LibraryId?, own: Board?): PlacedBlock? {
        val names = own?.let { sheets.namesOn(it) }.orEmpty()
        val layout = own?.called(names)
        val beside = open.beside(sheets.schematic)
        val update = beside.updated(sheets, layout, footprints)?.takeIf { it.added.isNotEmpty() } ?: return null
        val group = Uuid.random()
        val board = update.board.edited { add(Group(group, block.id.name, update.added, source)) }
        val rules = beside.rules.after(board)
        val handle = checkNotNull(board.handles[group])
        val done = layout?.let { Channels(rules.facts, Random.Default).withBlockLayout(handle, factsOf(it)) }
        if (done is BlockLayout.Done) {
            val placed = done.board.asSaved(done.board.membersOf(handle), layout).called(
                names.entries.associate {
                    it.value to it.key
                },
                handle,
            )
            return PlacedBlock(beside.with(rules.after(placed)), placed.membersOf(handle))
        }
        val inRows = board.inRows(board.membersOf(handle).toList(), Point.ZERO) { rules.facts.view[ItemKey(it)]?.box ?: Box.EMPTY }
        val lack = (done as? BlockLayout.Failed)?.reasons?.firstOrNull()
        return PlacedBlock(beside.with(rules.after(inRows)), board.membersOf(handle), lack)
    }

    /** This with its [parts] turned back to how they lie in [layout], as their first part was put down straight. */
    private fun Board.asSaved(parts: Set<Int>, layout: Board): Board {
        val now = parts.mapNotNull { items[it] as? Footprint }
        val before = layout.all<Footprint>().toList()
        val first = now.firstOrNull() ?: return this
        val center = now.middle()
        val was = before.middle()
        val turn = before.filter { it.source == first.source && it.isOnBack == first.isOnBack }
            .map { it.transform.rotation - first.transform.rotation }.distinct()
            .minByOrNull { turn ->
                now.sumOf { part ->
                    val at = (part.at - center).rotated(turn)
                    before.filter { it.source == part.source }.minOfOrNull { (it.at - was - at).run { dot(this) } } ?: 0L
                }
            } ?: return this
        return (TurnItems(parts, center, turn).applyTo(this) as? Outcome.Done)?.design ?: this
    }

    private fun List<Footprint>.middle() = Point((sumOf { it.at.x.toLong() } / size).toInt(), (sumOf { it.at.y.toLong() } / size).toInt())

    /** The board with a copy of [layout], which has no schematic. */
    private fun pasted(layout: Board, block: PartBlock, source: LibraryId?): PlacedBlock {
        val group = Uuid.random()
        val piece = layout.grouped(block.id, group).let { board ->
            board.edited { board.handles[group]?.let { set(it, (get(it) as Group).copy(source = source)) } }
        }
        val pasted = open.view.board.withPasted(piece, Random.Default, Pasting(PastedReferences.RENUMBER))
        val handle = checkNotNull(pasted.board.handles[pasted.ids.getValue(group)])
        return PlacedBlock(open.with(open.rules.after(pasted.board)), pasted.board.membersOf(handle))
    }

    private companion object {
        /** The grid of sheets, 1.27 mm. */
        const val GRID = 12_700
        const val APART = 16 * GRID

        fun onGrid(length: Int) = length.floorDiv(GRID) * GRID
    }
}
