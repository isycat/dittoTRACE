package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardLayers
import dittotrace.board.BoardShape
import dittotrace.board.edited
import dittotrace.drawing.LineStyle
import dittotrace.model.Layer
import dittotrace.model.Uuid

/** Whether this only helps to draw, as a construction curve of dittoCAD: it encloses nothing and is no part of what is made. */
internal val BoardShape.isConstruction: Boolean get() = CONSTRUCTION in properties

/**
 * This as a construction curve, or back as it was before. On a board that is a dashed line among the comments, which are not made. It
 * remembers its own layer and line, to have them back.
 */
internal fun BoardShape.asConstruction(isConstruction: Boolean): BoardShape = when {
    isConstruction == this.isConstruction -> this
    isConstruction -> copy(
        layer = Layer.COMMENTS,
        graphic = graphic.copy(stroke = graphic.stroke.copy(style = LineStyle.DASH)),
        properties = properties + (CONSTRUCTION to "${layer.fileName} ${graphic.stroke.style.name}"),
    )
    else -> {
        val (layer, style) = properties.getValue(CONSTRUCTION).split(' ').let { it.first() to it.last() }
        copy(
            layer = Layer.ofFileName(layer),
            graphic = graphic.copy(stroke = graphic.stroke.copy(style = LineStyle.entries.find { it.name == style } ?: LineStyle.DEFAULT)),
            properties = properties - CONSTRUCTION,
        )
    }
}

/** This with the shapes [ids] as construction curves, or all of them as they were where all are that already. */
internal fun Board.withConstruction(ids: Set<Uuid>): Board {
    val shapes = ids.mapNotNull { id -> handles[id]?.let { handle -> (items.find(handle) as? BoardShape)?.let { handle to it } } }
    val isOn = shapes.any { (_, shape) -> !shape.isConstruction }
    return edited { for ((handle, shape) in shapes) this[handle] = shape.asConstruction(isOn) }
}

private const val CONSTRUCTION = "Construction"
