package dittotrace.app

import dittotrace.drawing.Figure
import dittotrace.drawing.Fill
import dittotrace.drawing.Graphic
import dittotrace.drawing.StyledText
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.schematic.Field
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibraryGraphic
import dittotrace.schematic.LibraryItem
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.LibraryText
import dittotrace.schematic.PinDirection
import dittotrace.schematic.PinType
import kotlin.math.abs

/** Makes what a tool puts into [unit] of [symbol]. */
internal class NewInSymbol(private val symbol: LibrarySymbol, private val unit: Int) {
    /** The unit that new things belong to. */
    private val home = unit

    fun of(kind: SymbolPen, points: List<Point>): List<LibraryItem> = when (kind) {
        SymbolPen.PIN -> listOf(pin(points[0]))
        SymbolPen.RECTANGLE -> listOf(graphic(Figure.Rectangle(points[0], points[1]), Fill(Fill.Kind.BACKGROUND)))
        SymbolPen.LINE -> points.zipWithNext { from, to -> graphic(Figure.Segment(from, to)) }
        SymbolPen.CIRCLE -> listOf(graphic(Figure.Circle(points[0], points[1]), Fill(Fill.Kind.BACKGROUND)))
        SymbolPen.TEXT -> listOf(LibraryText(StyledText("Text", NewOnSheet.PLAIN), points[0], unit = home, bodyStyle = 1))
    }

    private fun graphic(figure: Figure, fill: Fill = Fill.NONE) = LibraryGraphic(Graphic(figure, fill = fill), unit = home, bodyStyle = 1)

    /** A pin with the next number, that points at the body. It is as long and of the type as the last one was. */
    private fun pin(at: Point): LibraryPin {
        val last = symbol.pins.lastOrNull()
        val number = (symbol.pins.mapNotNull { it.number.toIntOrNull() }.maxOrNull() ?: 0) + 1
        return LibraryPin(
            number = "$number",
            name = "$number",
            type = last?.type ?: PinType.PASSIVE,
            at = at,
            direction = towardsBody(at),
            length = last?.length ?: LibraryPin.DEFAULT_LENGTH,
            unit = home,
            bodyStyle = 1,
        )
    }

    private fun towardsBody(at: Point): PinDirection {
        val figures = symbol.itemsIn(unit).filter { symbol.items[it] is LibraryGraphic }
        val body = figures.fold(Box.EMPTY) { all, each -> all.merged(symbol.boxOf(each)) }
        val way = body.center - at
        val aside = abs(way.x) - body.width / 2
        val above = abs(way.y) - body.height / 2
        return when {
            aside >= above -> if (way.x >= 0) PinDirection.RIGHT else PinDirection.LEFT
            else -> if (way.y >= 0) PinDirection.DOWN else PinDirection.UP
        }
    }

    companion object {
        private const val HALF = 6 * PITCH
        private const val ABOVE = HALF + PITCH

        /** What a new part called [name] starts with: a box to put pins on. */
        fun part(name: LibraryId): LibrarySymbol = LibrarySymbol(
            id = name,
            fields = listOf(
                field(FieldKind.REFERENCE, "U", Point(0, -ABOVE)),
                field(FieldKind.VALUE, name.name, Point(0, ABOVE)),
                field(FieldKind.FOOTPRINT, "", Point.ZERO, isVisible = false),
                field(FieldKind.DATASHEET, "", Point.ZERO, isVisible = false),
            ),
            items = listOf(
                LibraryGraphic(
                    Graphic(Figure.Rectangle(Point(-HALF, -HALF), Point(HALF, HALF)), fill = Fill(Fill.Kind.BACKGROUND)),
                    unit = 1,
                    bodyStyle = 1,
                ),
            ),
        )

        private fun field(kind: FieldKind, text: String, at: Point, isVisible: Boolean = true) =
            Field(kind, kind.fixedName.orEmpty(), StyledText(text, NewOnSheet.PLAIN), at, isVisible = isVisible)
    }
}

/** This with [text] in the field of that [kind], which it gets where it has none. */
internal fun LibrarySymbol.with(kind: FieldKind, text: String): LibrarySymbol = if (field(kind) == null) {
    copy(fields = fields + Field(kind, kind.fixedName.orEmpty(), StyledText(text, NewOnSheet.PLAIN), isVisible = false))
} else {
    copy(fields = fields.map { if (it.kind == kind) it.withText(text) else it })
}
