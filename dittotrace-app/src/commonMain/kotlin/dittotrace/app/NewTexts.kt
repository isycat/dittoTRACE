package dittotrace.app

import dittotrace.drawing.HorizontalAlign
import dittotrace.drawing.Margins
import dittotrace.drawing.StyledText
import dittotrace.drawing.TextFormat
import dittotrace.drawing.VerticalAlign
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.schematic.TableCell
import dittotrace.schematic.TextBoxContent
import dittotrace.schematic.TextTable

/** A box from [from] to [to] with [text] in its upper left corner. */
internal fun newTextBox(text: String, from: Point, to: Point, format: TextFormat): TextBoxContent {
    val placed = format.copy(horizontal = HorizontalAlign.LEFT, vertical = VerticalAlign.TOP)
    return TextBoxContent(StyledText(text, placed), from, to, Margins(MARGIN))
}

/** An empty table with a heading, whose first cell starts at [at]. */
internal fun newTable(at: Point, format: TextFormat): TextTable {
    val cells = List(COLUMNS * ROWS) { i ->
        val text = if (i < COLUMNS) "Column ${i + 1}" else ""
        TableCell(Uuid.random(), newTextBox(text, at, at + Point(WIDE, HIGH), format))
    }
    return TextTable(Uuid.random(), List(COLUMNS) { WIDE }, List(ROWS) { HIGH }, cells).laidOut(upright = false)
}

private const val COLUMNS = 3
private const val ROWS = 3
private const val WIDE = 16 * PITCH
private const val HIGH = 2 * PITCH
private const val MARGIN = PITCH / 2
