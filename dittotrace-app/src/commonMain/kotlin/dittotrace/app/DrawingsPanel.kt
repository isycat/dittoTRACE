package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.Menu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.board.DrillFilter
import dittotrace.board.DrillMap
import dittotrace.board.GeneratedTable
import dittotrace.board.ItemKey
import dittotrace.board.TableUnit
import dittotrace.board.tables.markFigures
import dittotrace.board.tables.marks
import dittotrace.board.tables.withTableChanged
import dittotrace.board.tables.withTableText
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt

/** The drawings beside the board, and the settings of a table that is chosen. */
internal fun drawingPanels(document: DesignDocument): List<PanelSpec> {
    val drawings = document.drawings
    val list = PanelSpec(DRAWINGS, "Drawings", onRename = null, actions = { AddDrawing(drawings) }) { DrawingList(document) }
    return listOfNotNull(list.takeIf { drawings.isShown })
}

internal fun tablePanel(document: DesignDocument): PanelSpec? = document.drawings.table?.let { (handle, table) ->
    PanelSpec(TABLE, table.kind.title, onRename = null, icon = table.kind.icon) { TablePanel(document, handle, table) }
}

@Composable
private fun AddDrawing(drawings: Drawings) = Box {
    var isOpen by remember { mutableStateOf(false) }
    IconButton(DittoIcons.Add, "Add to the drawings", { isOpen = true }, opensMenu = true)
    if (isOpen) Menu({ isOpen = false }) { drawings.entries { isOpen = false } }
}

/** One of each kind, but for notes. */
internal fun Drawings.entries(onDone: () -> Unit = {}): List<MenuEntry> = (DrawingKind.entries - DrawingKind.LINES).map { kind ->
    val isThere = kind != DrawingKind.NOTES && kind in found
    MenuItem(kind.title, kind.icon, enabled = !isThere, why = "It is there already") {
        onDone()
        add(kind)
    }
}

@Composable
private fun DrawingList(document: DesignDocument) {
    val drawings = document.drawings
    val board = document.openBoard?.view?.board ?: return
    val found = drawings.found
    if (found.isEmpty()) {
        EmptyState("Sizes, tables and notes stand beside the board")
        return
    }
    Tree(
        items = DrawingKind.entries.filter { it in found }.map { kind ->
            val lines = if (kind == DrawingKind.NOTES) many(board.linesOf(found.getValue(kind)), "line") else ""
            TreeItem(kind, kind.title, icon = kind.icon, detail = lines, hidden = kind in drawings.hidden)
        },
        chosen = setOfNotNull(drawings.chosen),
        onChoose = { kinds ->
            if (kinds.isEmpty()) document.tools.choice.choose(emptySet())
            kinds.firstOrNull { it !in drawings.hidden }?.let(drawings::choose)
        },
        onHide = { kinds, isHidden -> drawings.show(kinds, !isHidden) },
        ordered = false,
        menu = { kind -> listOf(MenuItem("Delete", DittoIcons.Delete, deletes = true) { drawings.remove(kind) }) },
        letters = false,
    )
}

private enum class Holes(val words: String) { ALL("All"), PLATED("Plated"), BARE("Bare") }

private val DrillFilter.holes: Holes
    get() = if (!unplated) {
        Holes.PLATED
    } else if (!plated) {
        Holes.BARE
    } else {
        Holes.ALL
    }

/** What the chosen [table] lists, and how. */
@Composable
private fun ColumnScope.TablePanel(document: DesignDocument, handle: Int, table: GeneratedTable) = PropertyRows {
    val edits = TableEdits(document, handle)
    val source = table.source
    if (source is GeneratedTable.Holes) {
        PropertyRow("Holes") {
            Segments(Holes.entries.map { Choice(it, it.words) }, source.filter.holes) { holes ->
                val filter = source.filter.copy(plated = holes != Holes.BARE, unplated = holes != Holes.PLATED)
                edits.change("Holes in the table") { it.copy(source = source.copy(filter = filter)) }
            }
        }
    }
    PropertyRow("Sizes") {
        val units = listOf(Choice(TableUnit.MILLIMETRE, "mm"), Choice(TableUnit.INCH, "inch"))
        Segments(units, table.unit) { unit -> edits.change("Unit of the table") { it.copy(unit = unit) } }
    }
    PropertyRow("Text") {
        val height = table.body.cells.first().box.content.format.size.y / FlatEye.BOARD_UNITS
        NumberField(
            height,
            { if (it > 0) edits.write((it * FlatEye.BOARD_UNITS).roundToInt()) },
            "Text",
            Modifier.weight(1f),
            Measure.Millimetres,
            step = 0.1,
        )
    }
    if (source is GeneratedTable.Holes) {
        SwitchRow("Signs on the holes", edits.hasSigns, edits::showSigns)
        SwitchRow("Tolerances", table.columns.any { it.kind.word == TOLERANCE && it.isShown }, edits::showTolerances)
    }
}

@Composable
private fun <T> RowScope.Segments(choices: List<Choice<T>>, chosen: T, onChoose: (T) -> Unit) =
    SegmentedChoice(choices, chosen, { if (it != chosen) onChoose(it) }, Modifier.weight(1f), fill = true)

private const val TOLERANCE = "tolerance"

/** Changes the table [handle] of the board, each change as one step. */
private class TableEdits(private val document: DesignDocument, private val handle: Int) {
    private val facts get() = document.openBoard?.rules?.facts
    private val signs: List<Int>
        get() = document.drawings.found[DrawingKind.HOLES].orEmpty().filter { facts?.board?.items?.find(it) is DrillMap }
    val hasSigns: Boolean get() = signs.isNotEmpty()

    fun change(name: String, change: (GeneratedTable) -> GeneratedTable) {
        facts?.withTableChanged(handle, change = change)?.let { document.tools.choice.keep(name, it) }
    }

    fun write(height: Int) {
        facts?.withTableText(handle, height)?.let { document.tools.choice.keep("Text of the table", it) }
    }

    fun showSigns(isShown: Boolean) {
        val board = facts?.board ?: return
        val old = signs
        val changed = board.edited {
            if (isShown) add(DrillMap(Uuid.random(), Layer.DRAWINGS, markSize = DrawingLook.TEXT)) else old.forEach { remove(it) }
        }
        document.tools.choice.keep(if (isShown) "Signs on the holes" else "No signs on the holes", changed)
    }

    fun showTolerances(isShown: Boolean) = change(if (isShown) "Show tolerances" else "Hide tolerances") { table ->
        val others = table.columns.filter { it.kind.word != TOLERANCE }
        table.copy(columns = if (isShown) others + DrawingLook.column(table.source, TOLERANCE, "Tolerance") else others)
    }
}

/** What a hole or a row of a drill table is told by, as lines from one corner to the next. */
internal class Sign(val figures: List<Figure>, val text: String, val at: Point)

/** The signs in the drill tables of the board, and those on its holes where they are asked for. */
internal fun OpenBoard.signs(away: Set<Int>): List<Sign> {
    val found = ArrayList<Sign>()
    view.board.items.forEach { handle, item ->
        if (handle in away) return@forEach
        if (item is DrillMap && item.layer == Layer.DRAWINGS) {
            rules.facts.marks(item).mapTo(found) { Sign(it.figures, it.text, it.at) }
        }
        if (item is GeneratedTable && item.layer == Layer.DRAWINGS) found += item.signs()
    }
    return found
}

private fun GeneratedTable.signs(): List<Sign> {
    val holes = (source as? GeneratedTable.Holes)?.takeIf { it.markColumn in 0 until body.columnCount } ?: return emptyList()
    return holes.marks.filterKeys { it < body.rowCount }.map { (row, mark) ->
        val cell = body.cell(row, holes.markColumn).box
        val outline = cell.outline as Figure.Rectangle
        val middle = Point((outline.start.x + outline.end.x) / 2, (outline.start.y + outline.end.y) / 2)
        Sign(markFigures(mark, middle, (cell.content.format.size.y * SIGN_SIZE).toInt()), "", middle)
    }
}

/** Draws the [signs] as thin lines, however near the board is looked at. */
internal fun DrawScope.drawSigns(signs: List<Sign>, eye: FlatEye) {
    val width = 1.4.dp.toPx()
    for (figure in signs.flatMap { it.figures }) {
        when (figure) {
            is Figure.Segment -> drawLine(ON_COPPER, at(figure.start, eye), at(figure.end, eye), width)
            is Figure.Circle -> {
                val middle = at(figure.center, eye)
                drawCircle(ON_COPPER, (at(figure.edge, eye) - middle).getDistance(), middle, style = Stroke(width))
            }
            is Figure.Polygon -> {
                val corners = figure.line.let { line -> List(line.points.size) { at(line.points[it], eye) } }
                corners.indices.forEach { drawLine(ON_COPPER, corners[it], corners[(it + 1) % corners.size], width) }
            }
            else -> Unit
        }
    }
}

/** Draws the frame around the table that is chosen. */
internal fun DrawScope.drawTableFrame(document: DesignDocument, eye: FlatEye, accent: Color) {
    val (handle) = document.drawings.table ?: return
    val open = document.openBoard ?: return
    val box =
        (document.tools.choice.items + handle).mapNotNull { open.view[ItemKey(it)]?.box }.reduceOrNull { a, b -> a.merged(b) } ?: return
    val way = document.tools.choice.carried ?: Point.ZERO
    val (a, b) = at(box.origin + way, eye) to at(box.end + way, eye)
    val room = Offset(8.dp.toPx(), 8.dp.toPx())
    val corner = Offset(minOf(a.x, b.x), minOf(a.y, b.y)) - room
    val size = Offset(maxOf(a.x, b.x), maxOf(a.y, b.y)) + room - corner
    drawRoundRect(accent.copy(alpha = 0.12f), corner, Size(size.x, size.y), CornerRadius(8.dp.toPx()))
    drawRoundRect(accent, corner, Size(size.x, size.y), CornerRadius(8.dp.toPx()), Stroke(2.dp.toPx()))
}

/** How large a sign is beside the letters of its table. */
private const val SIGN_SIZE = 0.4
