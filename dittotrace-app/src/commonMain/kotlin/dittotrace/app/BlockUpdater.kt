package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.Footprint
import dittotrace.board.Group
import dittotrace.board.ItemKey
import dittotrace.board.LayerItem
import dittotrace.board.NetItem
import dittotrace.board.Track
import dittotrace.board.Via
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
import dittotrace.board.project.styledBy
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
import dittotrace.model.compareNatural
import dittotrace.netlist.NetlistSource
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.updated
import dittotrace.project.withBoards
import dittotrace.project.withSchematic
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.connectivity.Connectivity
import dittotrace.schematic.editing.PasteItems
import dittotrace.schematic.editing.UpdateBlock
import dittotrace.schematic.editing.asFragment
import dittotrace.schematic.editing.blockChanges
import dittotrace.schematic.editing.grouped
import dittotrace.schematic.view.SheetView
import kotlin.random.Random
import dittotrace.schematic.Group as SheetGroup

/** A schematic with a block on it, and the [ids] of what is of the block there. */
internal class BlockSheets(val schematic: Schematic, val ids: Set<Uuid>) {
    /** What the symbols call the footprints of [layout] that it knows by another library, by its own names for them. */
    fun namesOn(layout: Board): Map<LibraryId, LibraryId> {
        val wanted = HashSet<LibraryId>()
        for (file in schematic.files.values) {
            file.items.forEach { _, item ->
                val text = (item as? Symbol)?.takeIf { it.id in ids }?.field(FieldKind.FOOTPRINT)?.text
                text?.let(LibraryId::parse)?.let { wanted += it }
            }
        }
        return layout.namesFor(wanted)
    }
}

/** The names by which those who want footprints called [wanted] know the footprints of this from another library, by its own names. */
internal fun Board.namesFor(wanted: Set<LibraryId>): Map<LibraryId, LibraryId> {
    val own = all<Footprint>().map { it.source }.toSet()
    return (own - wanted).mapNotNull { id -> wanted.singleOrNull { it.name == id.name && it !in own }?.let { id to it } }.toMap()
}

/** This with other [names] for the footprints that have one of those, or only for those in the [group]. */
internal fun Board.called(names: Map<LibraryId, LibraryId>, group: Int? = null): Board {
    if (names.isEmpty()) return this
    val inside = group?.let { membersOf(it) }
    return edited {
        items.forEach { handle, item ->
            val name = (item as? Footprint)?.takeIf { inside == null || handle in inside }?.let { names[it.source] }
            if (name != null) set(handle, item.copy(source = name))
        }
    }
}

/**
 * The board of this with the parts that are new on the [sheets], with the footprints of [layout] where it has them, and with
 * the nets that the parts [known] have now.
 */
internal fun OpenBoard.updated(
    sheets: BlockSheets,
    layout: Board?,
    footprints: Map<LibraryId, Footprint>,
    known: Set<Uuid> = emptySet(),
): BoardUpdate? {
    val own = layout?.all<Footprint>().orEmpty().associateBy { it.source }
    val libraries = FootprintLibraries { id ->
        (own[id]?.forLibrary()?.copy(source = id) ?: footprints[id]?.styledBy(defaults))?.let { Lookup.Found(it) } ?: Lookup.NoItem
    }
    val names = sheets.ids.map { "$it" }
    val netlist = NetlistSource(sheets.schematic, Connectivity(ComputerClock).update(sheets.schematic), ComputerClock)
    // A net that is only called otherwise is named itself, and else the part whose pad changes.
    val board = view.board
    val pads = known.mapNotNull { id -> board.handles[id]?.let(board.items::find) as? Footprint }.flatMap { it.pads }
    val nets = pads.mapTo(HashSet()) { board.nets.name(it.net) }
    val parts = known.map { "$it" }
    return project.updated(netlist, libraries, ONLY_NEW, listOf(this.board)) { _, change ->
        (change.kind == ChangeId.Kind.ADD_PART && names.any { it in change.of }) ||
            (change.kind == ChangeId.Kind.NET && (change.of in nets || parts.any { it in change.of }))
    }.values.singleOrNull()
}

/** The only thing that comes to a board with a block is what is new on its sheet. What the block was laid out with keeps its looks. */
private val ONLY_NEW =
    BoardUpdateOptions(exchangesFootprints = false, updatesFields = false, overridesBoard = true, stylesFootprints = false)

internal fun factsOf(board: Board) = BoardFacts(BoardView(BoardTexts(board, ComputerClock)))

internal fun Board.withoutTracks(): Board {
    val wiring = items.handles.filter { items[it].isWiring }
    return edited { wiring.forEach(::remove) }
}

private val BoardItem.isWiring get() = this is NetItem && layers.copper.isNotEmpty() && this !is Footprint

/** Brings the copies of [block] in a design up to what it is in its library now, on the sheets and on the boards. */
internal class BlockUpdater(private val block: PartBlock, private val footprints: Map<LibraryId, Footprint>) {
    private class OnSheet(val path: String, val handle: Int, val group: SheetGroup)

    private val fragment = block.schematic?.asFragment()

    /** What is other in the library than in [project], or null where nothing is. */
    fun changeIn(project: Project): String? {
        val schematic = project.loadSchematic()
        val isDrawnAnew = schematic != null && schematic.copies().any { !schematic.isInStep(it) }
        val isLaidOutAnew = project.freeBoards().any { board ->
            val now = project.readBoard(board)
            now.copies().any { group -> laidOut(OpenBoard.of(project, board), group)?.let { !it.isLike(now, group) } == true }
        }
        return when {
            isDrawnAnew && isLaidOutAnew -> "Block changed, schematic and board"
            isDrawnAnew -> "Block changed, schematic"
            isLaidOutAnew -> "Block changed, board"
            else -> null
        }
    }

    /** [project] with all copies of the block as the library has it. A board where they can't be laid out so keeps them as they are. */
    fun update(project: Project): Project {
        val before = project.loadSchematic()
        val after = before?.let(::redrawn)
        val drawn = if (after == null || after === before) project else project.withSchematic(after)
        val boards = drawn.freeBoards().mapNotNull { board ->
            val open = OpenBoard.of(drawn, board)
            val changed = open.view.board.copies().fold(open) { now, group ->
                val whole = if (before != null && after != null && after !== before) now.withPartsOf(group, before, after) else now
                laidOut(whole, group)?.let { whole.with(whole.rules.after(it)) } ?: whole
            }
            if (changed === open) null else board to changed.view.board
        }
        return if (boards.isEmpty()) drawn else drawn.withBoards(boards.toMap(), filled = false)
    }

    private fun Schematic.copies(): List<OnSheet> {
        if (fragment == null) return emptyList()
        return files.flatMap { (path, file) ->
            file.items.handles.toList().mapNotNull { at ->
                (file.items[at] as? SheetGroup)?.takeIf { it.source == block.id && !it.isLocked }?.let { OnSheet(path, at, it) }
            }
        }
    }

    private fun Schematic.isInStep(copy: OnSheet) = blockChanges(copy.path, copy.handle, checkNotNull(fragment))?.isInStep != false

    private fun redrawn(schematic: Schematic): Schematic = schematic.copies().filterNot {
        schematic.isInStep(it)
    }.fold(schematic) { now, copy ->
        val update = UpdateBlock(copy.path, copy.handle, checkNotNull(fragment), Uuid.random())
        (update.applyTo(now) as? Outcome.Done)?.design ?: now
    }

    private fun Board.copies(): List<Uuid> = if (block.board ==
        null
    ) {
        emptyList()
    } else {
        all<Group>().filter { it.source == block.id && !it.isLocked }.map { it.id }.toList()
    }

    /** The board of this with what the block in [group] has more or less on its sheet [after] than [before]. */
    private fun OpenBoard.withPartsOf(group: Uuid, before: Schematic, after: Schematic): OpenBoard {
        val board = view.board
        val parts = board.partsOf(group).associateBy { it.origin.path.steps.lastOrNull() }
        val copy = before.copies().find { copy -> copy.group.members.any { it in parts } } ?: return this
        val now = (after.files[copy.path]?.items?.find(copy.handle) as? SheetGroup)?.members.orEmpty()
        val sheets = BlockSheets(after, now - copy.group.members)
        // The sheet can know the footprints by another library than the board of the block does.
        val names = block.board?.let(sheets::namesOn).orEmpty()
        val update = updated(sheets, block.board?.called(names), footprints, board.partsOf(group).map { it.id }.toSet())
        val gone = (copy.group.members - now).mapNotNull { parts[it]?.id }
        val new = update?.added.orEmpty()
        val own = names.entries.associate { (own, wanted) -> wanted to own }
        val from = update?.board ?: board
        return with(
            rules.after(
                from.edited {
                    val handle = checkNotNull(from.handles[group])
                    val old = get(handle) as Group
                    set(handle, old.copy(members = old.members - gone.toSet() + new))
                    for (id in new) {
                        val at = from.handles[id] ?: continue
                        val part = get(at) as? Footprint ?: continue
                        own[part.source]?.let { set(at, part.copy(source = it)) }
                    }
                    gone.forEach { id -> from.handles[id]?.let(::remove) }
                },
            ),
        )
    }

    /** The board of [open] with [group] laid out as the block is, or null where its parts are others. */
    private fun laidOut(open: OpenBoard, group: Uuid): Board? {
        val now = open.view.board
        val handle = now.handles[group] ?: return null
        val own = block.board ?: return null
        // One that was put there without its tracks stays without them.
        val hasTracks = now.membersOf(handle).any { now.items.find(it)?.isWiring == true }
        val names = own.namesFor(now.partsOf(group).map { it.source }.toSet())
        val layout = (if (hasTracks) own else own.withoutTracks()).called(names)
        val done = Channels(open.rules.facts, Random.Default).withBlockLayout(handle, factsOf(layout)) as? BlockLayout.Done
        return done?.board
    }
}

/** The boards that can be changed. */
private fun Project.freeBoards(): List<ProjectBoard> = head.boards.filter { !it.isLocked }
