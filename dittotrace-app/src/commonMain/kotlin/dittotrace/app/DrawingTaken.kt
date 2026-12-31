package dittotrace.app

import dittotrace.board.BoardShape
import dittotrace.board.Group
import dittotrace.board.edited
import dittotrace.drawing.Graphic
import dittotrace.drawing.box
import dittotrace.drawing.files.DrawingUse
import dittotrace.drawing.files.ReadDrawing
import dittotrace.geometry.Box
import dittotrace.geometry.Flip
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.schematic.Drawing
import dittotrace.schematic.Schematic
import dittotrace.schematic.editing.AddItems
import dittotrace.schematic.Group as SheetGroup

/** How a drawing comes into a design. */
internal data class DrawingWish(
    /** The layer of the board that it comes on. Sheets have none. */
    val layer: Layer,
    /** Whether only its lines come, and not what they fill. */
    val isOutline: Boolean,
    /** How wide lines are that have no width of their own. */
    val lineWidth: Int,
    /** Its size, as a part of that in the file. */
    val scale: Double = 1.0,
    val isMirrored: Boolean = false,
    /** Whether it comes where the person puts it, and not where its file has it. */
    val byHand: Boolean = true,
    /** The layers of the drawing that stay behind. */
    val without: Set<String> = emptySet(),
) {
    /** An outline has lines only. */
    val use: DrawingUse get() = DrawingUse(isOutline = isOutline || layer == Layer.EDGE_CUTS, lineWidth = lineWidth, scale = scale)
}

/** What of a drawing comes into a design, about [middle] or where the file has it. */
internal class DrawingTaken(private val name: String, read: ReadDrawing, private val wish: DrawingWish, middle: Point) {
    val graphics: List<Graphic>
    val box: Box

    init {
        val wanted = read.shapes.filter { it.layer !in wish.without }.map { it.graphic }
        val turned = if (wish.isMirrored) wanted.map { it.mirrored(wanted.around().center, Flip.LEFT_RIGHT) } else wanted
        val way = if (wish.byHand) middle - turned.around().center else Point.ZERO
        graphics = if (way == Point.ZERO) turned else turned.map { it.moved(way) }
        box = graphics.around()
    }

    /** The board of [open] with it, and the handles of what is new. Several shapes are one group. */
    fun on(open: OpenBoard): PlacedBlock {
        val before = open.view.board
        val shapes = graphics.map { BoardShape(Uuid.random(), it, wish.layer) }
        val board = before.edited {
            shapes.forEach { add(it) }
            if (shapes.size > 1) add(Group(Uuid.random(), name, shapes.map { it.id }))
        }
        val items = HashSet<Int>()
        board.items.changesSince(before.items) { handle, old, now -> if (old == null && now !is Group) items += handle }
        return PlacedBlock(open.with(open.rules.after(board)), items)
    }

    /** [schematic] with it on the sheet in the file at [path]. */
    fun on(schematic: Schematic, path: String): Schematic? {
        val shapes = graphics.map { Drawing(Uuid.random(), it) }
        val group = SheetGroup(Uuid.random(), name, shapes.mapTo(LinkedHashSet()) { it.id }).takeIf { shapes.size > 1 }
        return (AddItems(path, shapes + listOfNotNull(group), Uuid.random()).applyTo(schematic) as? Outcome.Done)?.design
    }

    private fun List<Graphic>.around(): Box = fold(Box.EMPTY) { all, graphic -> all.merged(graphic.box) }
}
