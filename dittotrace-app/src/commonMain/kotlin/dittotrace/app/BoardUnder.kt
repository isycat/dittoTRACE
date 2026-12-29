package dittotrace.app

import dittotrace.board.Group
import dittotrace.board.ItemKey
import dittotrace.board.Pad
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PadItem
import dittotrace.geometry.Point

/**
 * All that is drawn at [at] or up to [reach] away on the board of [document], for the list of a press held still there: first the pads,
 * tracks and other things, then the copper areas, then the parts that they are in, and last the groups.
 */
internal fun BoardChoice.under(document: DesignDocument, at: Point, reach: Int): List<Under> {
    val view = view ?: return emptyList()
    val pieces = picker.pieces(at, reach)
    val things = pieces.filter { it.parent == null && it !is FootprintItem }.map { it.key.handle }
    val single = pieces.filter { it is PadItem || (it.parent == null && it !is FootprintItem) }.map { piece ->
        val part = piece.parent
        if (piece is PadItem && part != null) {
            val pad = ChosenPad(piece.key.handle, part.item, piece.key.index)
            val name = if (pad.pad.kind == Pad.Kind.HOLE) "${pad.name}, hole" else pad.name
            Under(name, detail = document.netName(piece.net), around = document.around(piece)) { adds ->
                take(setOf(pad.handle), adds, pad.index)
            }
        } else {
            whole(document, piece.key.handle)
        }
    }
    val areas = picker.areasAt(at) - things.toSet()
    val parts = pieces.filter { it.parent != null || it is FootprintItem }.map { it.key.handle }.distinct()
    val groups = (things + areas + parts).flatMap(view.board::groupsOf).distinct()
    return single + (areas + parts).map { whole(document, it) } + groups.map { group ->
        val members = view.board.membersOf(group)
        val name = (view.board.items.find(group) as? Group)?.name.orEmpty()
        val box = members.mapNotNull { view[ItemKey(it)] }.map { if (it is FootprintItem) picker.body(it)?.box ?: it.box else it.box }
            .reduceOrNull { all, next -> all.merged(next) }
        Under(name.ifEmpty { "Group" }, detail = many(members.size, "thing"), around = Around(box)) { adds -> take(members, adds) }
    }
}

private fun BoardChoice.whole(document: DesignDocument, handle: Int): Under {
    val item = view?.get(ItemKey(handle))
    return Under(
        nameOf(document, setOf(handle)),
        detail = item?.let(document::about).orEmpty(),
        around = item?.let(document::around) ?: Around(),
    ) { adds -> take(setOf(handle), adds) }
}

/** Chooses [items] and no more, or with [adds] these too, and where [pad] is given only that one of the part. */
private fun BoardChoice.take(items: Set<Int>, adds: Boolean, pad: Int? = null) {
    if (adds) choose(this.items + items) else choose(items, pad)
}
