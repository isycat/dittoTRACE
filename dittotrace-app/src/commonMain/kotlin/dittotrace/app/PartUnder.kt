package dittotrace.app

import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.Pad
import dittotrace.drawing.Figure
import dittotrace.schematic.LibraryGraphic
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibrarySymbol

/** The [hits] in the symbol for the list of a held press, where [choose] chooses one or adds it. */
internal fun LibrarySymbol.under(hits: List<Int>, choose: (Int, adds: Boolean) -> Unit): List<Under> = hits.map { index ->
    val item = items.getOrNull(index)
    val name = when (item) {
        is LibraryPin -> "Pin ${item.number}"
        is LibraryGraphic -> item.graphic.figure.title
        else -> "Text"
    }
    Under(name, detail = (item as? LibraryPin)?.name.orEmpty(), around = Around(boxOf(index))) { choose(index, it) }
}

/** What a thing in a footprint is called. */
internal val BoardItem.inFootprint: String
    get() = when (this) {
        is Pad -> if (kind == Pad.Kind.HOLE) "Hole" else "Pad $number"
        is BoardText -> "Text"
        is BoardShape -> graphic.figure.title
        else -> "Drawing"
    }

/** What a drawn figure is called. */
internal val Figure.title: String
    get() = when (this) {
        is Figure.Circle -> "Circle"
        is Figure.Rectangle -> "Rectangle"
        is Figure.Segment -> "Line"
        is Figure.Arc -> "Arc"
        else -> "Drawing"
    }
