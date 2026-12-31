package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.FootprintField
import dittotrace.board.Group
import dittotrace.board.ItemKey
import dittotrace.board.editing.ChangeItems
import dittotrace.board.editing.FlipItems
import dittotrace.board.editing.GroupItems
import dittotrace.board.editing.SetFields
import dittotrace.board.editing.TurnItems
import dittotrace.board.editing.UngroupItems
import dittotrace.board.project.styledBy
import dittotrace.geometry.Angle
import dittotrace.model.Command
import dittotrace.model.LibraryId
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.model.UuidPath
import dittotrace.model.compareNatural
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.editing.SymbolAttribute

/** Changes all things that are chosen on the board of [document] at once, each change as one step. */
internal class SeveralEdits(private val document: DesignDocument, private val choice: BoardChoice) {
    private val open get() = document.openBoard

    /** The chosen parts by their handles, or none where anything else is chosen too. */
    val parts: Map<Int, Footprint>
        get() {
            val board = open?.view?.board ?: return emptyMap()
            val found = choice.items.associateWith { board.items.find(it) as? Footprint ?: return emptyMap() }
            return found.takeIf { it.size > 1 }.orEmpty()
        }

    fun setValue(text: String) = changeParts("Change value", mapOf(FieldKind.VALUE.fixedName!! to text)) {
        listOf(SetFields(it.keys, mapOf(FootprintField.VALUE to text)))
    }

    fun fit(isFitted: Boolean) = changeParts("Fitted", attributes = mapOf(SymbolAttribute.NOT_FITTED to !isFitted)) { parts ->
        listOf(
            ChangeItems(
                parts.entries.associate { (handle, part) ->
                    val attributes = Footprint.Attribute.NOT_FITTED.let { if (isFitted) part.attributes - it else part.attributes + it }
                    ItemKey(handle) to part.copy(attributes = attributes)
                },
                "Fitted",
            ),
        )
    }

    /** Turns each part around its own place until it stands at [angle]. */
    fun turnTo(angle: Angle) = changeParts("Rotate") { parts ->
        parts.map { (handle, part) -> TurnItems(setOf(handle), part.at, angle - part.transform.rotation) }
    }

    /** Brings each part that is not there yet to the back or the front, at its own place. */
    fun bringTo(isBack: Boolean) = changeParts("Change side") { parts ->
        parts.filterValues { it.isOnBack != isBack }.map { (handle, part) -> FlipItems(setOf(handle), part.at) }
    }

    /** The footprints of the libraries that have the pads that all chosen [parts] have, those in use among them. */
    fun footprintsFor(parts: Collection<Footprint>): List<LibraryId> {
        val used = parts.map { it.source }.distinct()
        val pads = parts.map { it.padNumbers }.distinct().singleOrNull() ?: return used
        val others = document.shelf.newest.footprints.filterValues { it.padNumbers == pads }.keys
        val onBoard = open?.view?.board?.all<Footprint>().orEmpty().filter { it.padNumbers == pads }.map { it.source }
        return (used + onBoard + others).distinct().sortedWith { a, b -> compareNatural(a.name, b.name) }
    }

    fun setFootprint(id: LibraryId) {
        val library = document.shelf.newest.footprints[id]?.let { open?.defaults?.let(it::styledBy) ?: it }
            ?: open?.view?.board?.all<Footprint>()?.find { it.source == id }
            ?: return
        changeParts("Change footprint", mapOf(FieldKind.FOOTPRINT.fixedName!! to "$id")) { parts ->
            val others = parts.filterValues { it.source != id }.mapValues { library }
            listOf(Exchange(others))
        }
    }

    /** The group that all that is chosen makes up, by its handle, or null where that is none. */
    val group: Int?
        get() {
            val board = open?.view?.board ?: return null
            val first = choice.items.firstOrNull() ?: return null
            return board.groupsOf(first).lastOrNull { board.membersOf(it) == choice.items }
        }

    fun group() = when {
        choice.items.size < 2 -> choice.refusal = TWO_FIRST
        group != null -> choice.refusal = GROUP_ALREADY
        else -> choice.edit(GroupItems(choice.items, Uuid.random()))
    }

    fun ungroup() {
        val group = group
        if (group == null) choice.refusal = GROUP_FIRST else choice.edit(UngroupItems(setOf(group)))
    }

    /** Makes [commands] of the chosen parts, and brings the symbols of the parts along where [texts] or [attributes] are given for them. */
    private fun changeParts(
        name: String,
        texts: Map<String, String> = emptyMap(),
        attributes: Map<SymbolAttribute, Boolean> = emptyMap(),
        commands: (Map<Int, Footprint>) -> List<Command<Board>>,
    ) {
        val open = open ?: return
        val parts = parts
        var board = open.view.board
        for (command in commands(parts)) {
            when (val outcome = command.applyTo(board)) {
                is Outcome.Refused -> return Unit.also { choice.refusal = outcome.reason }
                is Outcome.Done -> board = outcome.design
            }
        }
        val before = document.project.loadSchematic().takeIf { texts.isNotEmpty() || attributes.isNotEmpty() }
        val after = parts.values.fold(before) { now, part ->
            now?.keyOf(part.origin.path)?.let { now.withPart(it, texts, attributes) }
                ?: now
        }
        choice.refusal = null
        if (after == null || after == before) return choice.keep(name, board)
        val rules = if (board === open.view.board) open.rules else open.rules.after(board)
        document.change(name, open.with(rules).beside(after))
    }

    /** Gives parts the footprints of a library, each by the handle of the part. */
    private class Exchange(private val new: Map<Int, Footprint>) : Command<Board> {
        override val name get() = "Change footprint"

        override fun applyTo(design: Board): Outcome<Board> =
            if (new.isEmpty()) Outcome.Done(design) else Outcome.Done(NewerPart.exchanged(design, new))
    }
}

internal val Footprint.padNumbers: Set<String> get() = pads.mapNotNullTo(HashSet()) { pad -> pad.number.takeIf { it.isNotEmpty() } }

/** Names the symbol that a part on the board has at [path], which leaves out the first step. */
internal fun Schematic.keyOf(path: UuidPath): PartKey? {
    val id = path.steps.lastOrNull() ?: return null
    val place = hierarchy.places.find { it.path.steps.drop(1) == path.steps.dropLast(1) } ?: return null
    var found: Int? = null
    fileAt(place)?.items?.forEach { handle, item -> if (item is Symbol && item.id == id) found = handle }
    return found?.let { PartKey(place.path, it) }
}

/** The groups that the thing at [handle] is in, the innermost first. */
internal fun Board.groupsOf(handle: Int): List<Int> {
    val groups = LinkedHashMap<Int, Group>()
    items.forEach { at, item -> if (item is Group) groups[at] = item }
    val found = ArrayList<Int>()
    var id = items.find(handle)?.id
    while (id != null) {
        val next = groups.entries.find { (at, group) -> id in group.members && at !in found } ?: break
        found += next.key
        id = next.value.id
    }
    return found
}

/** All that is in the group at [group], and in those within it. */
internal fun Board.membersOf(group: Int): Set<Int> {
    val found = HashSet<Int>()
    val left = arrayListOf(group)
    val seen = HashSet<Int>()
    while (left.isNotEmpty()) {
        val next = left.removeLast()
        if (!seen.add(next)) continue
        when (val item = items.find(next)) {
            null -> Unit
            is Group -> item.members.mapNotNullTo(left) { handles[it] }
            else -> found += next
        }
    }
    return found
}
