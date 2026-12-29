package dittotrace.app

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.drawing.Fill
import dittotrace.drawing.Graphic
import dittotrace.drawing.box
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.distanceTo
import dittotrace.model.Layer
import dittotrace.model.Uuid
import kotlin.math.roundToInt

/** What of a rectangle is held when something else about it changes. */
internal enum class ShapeTie(val words: String) { WIDTH("Width"), HEIGHT("Height"), MIDDLE("Middle") }

/** The one drawn shape that is chosen on the board of [document]. */
internal class ShapeEdits(private val document: DesignDocument) {
    private val board: Board? get() = document.openBoard?.view?.board
    private val choice get() = document.tools.choice

    val shape: BoardShape?
        get() = choice.items.singleOrNull()?.let { board?.items?.find(it) } as? BoardShape

    val ties: Set<ShapeTie> get() = shape?.let { board?.tiesOf(it) }.orEmpty()

    /** Whether the board has a hole or notch where the shape is: it lies on the outline's layer, within an outline. */
    val isCut: Boolean get() = shape?.let { it.layer == Layer.EDGE_CUTS && board?.hasOutlineAround(it) == true } == true

    private fun change(name: String, change: (BoardShape) -> BoardShape) {
        val shape = shape ?: return
        val board = board ?: return
        if (shape.isLocked) return Unit.also { choice.refusal = "This is locked" }
        val new = change(shape)
        val ties = board.tiesOf(shape)
        choice.keep(name, board.edited { set(board.handles.getValue(shape.id), new) }.withTies(new, ties))
    }

    fun resize(width: Int, height: Int) = change("Change size") { shape ->
        val old = shape.figure as? Figure.Rectangle ?: return@change shape
        val box = old.box
        val corner = if (ShapeTie.MIDDLE in ties) Point(box.center.x - width / 2, box.center.y - height / 2) else box.origin
        val radius = old.cornerRadius.coerceAtMost(minOf(width, height) / 2)
        shape.with(Figure.Rectangle(corner, Point(corner.x + width, corner.y + height), radius))
    }

    fun round(radius: Int) = change("Change corners") { shape ->
        val old = shape.figure as? Figure.Rectangle ?: return@change shape
        shape.with(old.copy(cornerRadius = radius.coerceAtMost(minOf(old.box.width, old.box.height).toInt() / 2)))
    }

    fun setAcross(diameter: Int) = change("Change size") { shape ->
        val center = (shape.figure as? Figure.Circle)?.center ?: return@change shape
        shape.with(Figure.Circle(center, Point(center.x + diameter / 2, center.y)))
    }

    fun move(layer: Layer) = change("Change layer") { it.copy(layer = layer) }

    fun draw(width: Int) = change("Change line") { it.copy(graphic = it.graphic.copy(stroke = it.graphic.stroke.copy(width = width))) }

    fun tie(ties: Set<ShapeTie>) {
        val shape = shape ?: return
        val board = board ?: return
        choice.keep("Change ties", board.withTies(shape, ties))
    }

    fun cut(isCut: Boolean) {
        val shape = shape ?: return
        if (isCut && board?.hasOutlineAround(shape) != true) {
            choice.refusal = "Draw the outline of the board around it first"
            return
        }
        change("Cut out of the board") {
            if (isCut) it.copy(layer = Layer.EDGE_CUTS, graphic = it.graphic.copy(fill = Fill.NONE)) else it.copy(layer = Layer.DRAWINGS)
        }
    }

    /** The lengths that stand on the drawing beside the chosen shape, each with its place: over it and right of it. */
    fun labels(): List<Pair<Point, String>> {
        val box = (shape?.figure as? Figure.Rectangle)?.box ?: return emptyList()
        return listOf(
            Point(box.center.x, box.top) to shortMillimetres(box.width.toInt()),
            Point(box.right, box.center.y) to shortMillimetres(box.height.toInt()),
        )
    }
}

private val Figure.Rectangle.box: Box get() = Box.ofCorners(start, end)

private fun BoardShape.with(figure: Figure) = copy(graphic = graphic.copy(figure = figure))

/** Whether [shape] is within what the other shapes on the outline's layer enclose. */
private fun Board.hasOutlineAround(shape: BoardShape): Boolean {
    val box = shape.figure.extent()
    val others = all<BoardShape>().filter { it.id != shape.id && it.layer == Layer.EDGE_CUTS }.map { it.figure.extent() }.toList()
    val around = others.reduceOrNull(Box::merged) ?: return false
    return around.left < box.left && around.right > box.right && around.top < box.top && around.bottom > box.bottom
}

private fun Figure.extent(): Box = Graphic(this).box

private const val TIES = "dittotrace.ties"
private const val MIDDLE = "middle"

/** The corners that the lengths of a rectangle are between, by their numbers. */
private val SIDES = mapOf(ShapeTie.WIDTH to (0 to 1), ShapeTie.HEIGHT to (1 to 2))

private fun BoardShape.corners(tie: ShapeTie): List<Constraint.Member> =
    SIDES.getValue(tie).toList().map { Constraint.Member(id, Constraint.Anchor.VERTEX, it) }

private fun Constraint.holds(shape: BoardShape, tie: ShapeTie) =
    kind == Constraint.Kind.FIXED_LENGTH && members.size == 2 && members.toSet() == shape.corners(tie).toSet()

internal fun Board.tiesOf(shape: BoardShape): Set<ShapeTie> {
    val constraints = all<Constraint>().toList()
    val lengths = SIDES.keys.filter { tie -> constraints.any { it.holds(shape, tie) } }
    return lengths.toSet() + setOfNotNull(ShapeTie.MIDDLE.takeIf { shape.properties[TIES] == MIDDLE })
}

/** This with [shape], which is on it, held by [ties] at the size it has. */
internal fun Board.withTies(shape: BoardShape, ties: Set<ShapeTie>): Board = edited {
    val box = (shape.figure as? Figure.Rectangle)?.box ?: return@edited
    val properties = if (ShapeTie.MIDDLE in ties) shape.properties + (TIES to MIDDLE) else shape.properties - TIES
    if (properties != shape.properties) set(handles.getValue(shape.id), shape.copy(properties = properties))
    for (tie in SIDES.keys) {
        val length = (if (tie == ShapeTie.WIDTH) box.width else box.height).toDouble()
        val there = all<Constraint>().find { it.holds(shape, tie) }
        when {
            tie !in ties -> there?.let { remove(handles.getValue(it.id)) }
            there == null -> add(Constraint(Uuid.random(), Constraint.Kind.FIXED_LENGTH, shape.corners(tie), length))
            there.value != length -> set(handles.getValue(there.id), there.copy(value = length))
        }
    }
}

/** How large the chosen shape is, how it is drawn and where, and whether it is cut out of the board. */
@Composable
internal fun ShapePanel(shape: BoardShape, document: DesignDocument) = PropertyRows {
    val edits = document.tools.shapes
    when (val figure = shape.figure) {
        is Figure.Rectangle -> OfRectangle(figure, edits)
        is Figure.Circle -> PropertyRow("Across") {
            Length("Across", (2 * figure.center.distanceTo(figure.edge)).roundToInt()) { edits.setAcross(it) }
        }
        else -> Unit
    }
    PropertyRow("Line") { Length("Line", shape.graphic.stroke.width) { edits.draw(it) } }
    OnLayer(shape.layer, document, listOf(Layer.EDGE_CUTS)) { edits.move(it) }
    if (shape.figure is Figure.Rectangle || shape.figure is Figure.Circle) {
        SwitchRow("Cut out of the board", edits.isCut, { edits.cut(it) })
    }
    SwitchRow("Locked", shape.isLocked, { document.tools.edits.lock(it) })
}

@Composable
private fun OfRectangle(figure: Figure.Rectangle, edits: ShapeEdits) {
    val box = figure.box
    val (width, height) = box.width.toInt() to box.height.toInt()
    PropertyRow("Size") {
        Length("Width", width) { edits.resize(it, height) }
        Length("Height", height) { edits.resize(width, it) }
    }
    PropertyRow("Corners") { RuleLength("Corners", figure.cornerRadius, null, least = 0) { edits.round(it) } }
    PropertyRow("Ties") { TieMenu(edits) }
}

@Composable
private fun RowScope.Length(name: String, length: Int, onSet: (Int) -> Unit) = RuleLength(name, length, null, onSet = onSet)

@Composable
private fun RowScope.TieMenu(edits: ShapeEdits) {
    SelectField(TIE_CHOICES, edits.ties, { edits.tie(it) }, "Ties", Modifier.weight(1f))
}

/** Every choice of ties by its name, the most first. */
private val TIE_CHOICES: List<Option<Set<ShapeTie>>> = (0 until (1 shl ShapeTie.entries.size))
    .map { bits -> ShapeTie.entries.filterTo(LinkedHashSet()) { bits and (1 shl it.ordinal) != 0 } }
    .sortedByDescending { it.size }
    .map { ties -> Option(ties, ties.joinToString(", ") { it.words }.lowercase().replaceFirstChar(Char::uppercase).ifEmpty { "None" }) }
