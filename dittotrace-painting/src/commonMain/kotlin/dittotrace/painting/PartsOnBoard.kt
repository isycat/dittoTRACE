package dittotrace.painting

import dittotrace.board.BoardShape
import dittotrace.board.FootprintField
import dittotrace.board.ItemKey
import dittotrace.board.Pad
import dittotrace.board.view.BoardOutline
import dittotrace.board.view.BoardView
import dittotrace.board.view.DrawnItem
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PlacedItem
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.PolygonSet
import dittotrace.model.Layer

/** The layers on one side of a board that say what a part looks like. */
internal enum class PartSide(val assembly: Layer, val room: Layer, val print: Layer) {
    FRONT(Layer.FRONT_FABRICATION, Layer.FRONT_COURTYARD, Layer.FRONT_SILK),
    BACK(Layer.BACK_FABRICATION, Layer.BACK_COURTYARD, Layer.BACK_SILK),
    ;

    /** Where the name of a part can be. */
    val named: List<Layer> get() = listOf(print, assembly)
}

/**
 * The lines that show the shape of each part on this [side]: those for assembly, which are its body. A part without them shows the
 * room it needs, and one without that its print.
 */
internal fun BoardView.bodies(side: PartSide): List<PlacedItem> = board.items.handles.flatMap { handle ->
    val lines = (this[ItemKey(handle)] as? FootprintItem)?.parts.orEmpty().filter { it is DrawnItem && it.item is BoardShape }
    listOf(side.assembly, side.room, side.print).firstNotNullOfOrNull { layer ->
        lines.filter { layer in it.layers }.ifEmpty { null }
    }.orEmpty()
}

/** Whether this is drawn in a footprint on a layer for notes, where makers of footprints put lines that only help to draw them. */
internal val PlacedItem.isNoteInPart: Boolean get() = footprint != null && this is DrawnItem && Layer.DRAWINGS in layers

internal val PlacedItem.isPartName: Boolean
    get() = key.part == ItemKey.Part.FIELD && footprint?.fields?.getOrNull(key.index)?.name == FootprintField.REFERENCE

/** Whether copper goes around the hole of this and through it. */
internal val PlacedItem.isPlated: Boolean get() = (item as? Pad)?.kind != Pad.Kind.HOLE

/** Adds the copper of this around its hole, as the outermost layer has it that this is on. */
internal fun PlacedItem.addRingTo(into: PolygonSet, stack: List<Layer>, error: Int) {
    val layer = stack.firstOrNull { it in layers } ?: return
    addTo(into, layer, 0, error, ErrorSide.INSIDE)
}

/** What the board itself covers, which only depends on what is drawn on the layer of its [edges]. */
internal class Face(private val view: BoardView, private val edges: List<PlacedItem>) {
    /** Nothing where the edge isn't closed. */
    val area: PolygonSet by lazy { BoardOutline.of(view.board).run { if (isWhole) area else PolygonSet() } }

    fun isOf(others: List<PlacedItem>): Boolean = edges.size == others.size && edges.indices.all { edges[it] === others[it] }
}
