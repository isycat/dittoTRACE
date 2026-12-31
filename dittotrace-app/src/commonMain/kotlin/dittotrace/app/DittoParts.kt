package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.drawing.Figure
import dittotrace.drawing.Fill
import dittotrace.drawing.Graphic
import dittotrace.drawing.HorizontalAlign
import dittotrace.drawing.StyledText
import dittotrace.footprints.FootprintWish
import dittotrace.footprints.UsualParts
import dittotrace.footprints.footprint
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.schematic.Field
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibraryGraphic
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.PinDirection
import dittotrace.schematic.PinType

/** The library that comes with the app: what almost every design needs, with the footprints that are usual for it. */
internal object DittoParts {
    const val NAME = "ditto parts"

    /** All of it, which takes a moment to make. */
    val libraries: PartLibraries by lazy { PartLibraries(symbols().associateBy { it.id }, footprints()) }

    private fun footprints(): Map<LibraryId, Footprint> = UsualParts.all.entries.associate { (name, shape) ->
        val id = LibraryId(NAME, name.filterNot { it in LibraryId.FORBIDDEN })
        id to shape.footprint(FootprintWish(name = id.name)).copy(source = id)
    }

    private fun symbols(): List<LibrarySymbol> = DRAWN.map(::symbol) + UsualChip.ALL.map(::chip) +
        ROWS_OF_ONE.map { connector(it, columns = 1) } + ROWS_OF_TWO.map { connector(it, columns = 2) }

    private fun symbol(sketch: Sketch): LibrarySymbol {
        val right = sketch.shapes.flatMap { it.corners }.maxOf { it.x } + STEP * BESIDE
        return made(sketch.name, sketch.letter, sketch.footprint, right, sketch.shapes.map(::graphic) + pins(sketch)).copy(
            keywords = sketch.keywords,
            footprintFilters = sketch.filters,
            showsPinNames = false,
            showsPinNumbers = sketch.pins.count { it == ';' } > 1,
        )
    }

    /** Pins as `number name x y way length`, one after another with `;` between them. */
    private fun pins(sketch: Sketch) = sketch.pins.split(';').map { text ->
        val (number, name, x, y) = text.trim().split(' ')
        val way = text.substringAfterLast(' ')
        val type = if (name in INPUTS) PinType.INPUT else PinType.PASSIVE
        LibraryPin(
            number,
            name,
            type,
            at = at(x.toInt(), y.toInt()),
            direction = WAYS.getValue(way.first()),
            length =
            way.drop(1).toInt() * STEP,
        )
    }

    private fun graphic(shape: Shape) =
        LibraryGraphic(Graphic(shape.figure, fill = if (shape.isBody) Fill(Fill.Kind.BACKGROUND) else Fill.NONE))

    private fun connector(rows: Int, columns: Int): LibrarySymbol {
        val halfWidth = if (columns == 1) CONNECTOR else CONNECTOR * 2
        val top = -(rows - 1) / 2 * ROW
        val body = Shape(Figure.Rectangle(at(-halfWidth, top - ROW / 2), at(halfWidth, top + (rows - 1) * ROW + ROW / 2)), isBody = true)
        val pins = (0 until rows * columns).map { i ->
            val isLeft = i % columns == 0
            val x = if (isLeft) -halfWidth - LONG_PIN else halfWidth + LONG_PIN
            val number = "${i + 1}"
            LibraryPin(
                number,
                number,
                PinType.PASSIVE,
                at = at(x, top + i / columns * ROW),
                direction = if (isLeft) PinDirection.RIGHT else PinDirection.LEFT,
                length = LONG_PIN * STEP,
            )
        }
        val name = "Connector ${columns}x$rows"
        return made(name, "J", "Pin header ${columns}x$rows", (halfWidth + BESIDE) * STEP, listOf(graphic(body)) + pins)
            .copy(keywords = "connector header pins", footprintFilters = listOf("*${columns}x$rows"), showsPinNames = false)
    }

    private fun chip(chip: UsualChip) = made(chip.name, "U", chip.footprint, chip.rightEdge, chip.items, chip.textRow)
        .copy(keywords = chip.keywords, footprintFilters = listOf(chip.footprint))

    private fun made(
        name: String,
        letter: String,
        footprint: String,
        right: Int,
        items: List<dittotrace.schematic.LibraryItem>,
        row: Int = STEP * TEXT_ROW,
    ) = LibrarySymbol(
        id = LibraryId(NAME, name),
        fields = listOf(
            field(FieldKind.REFERENCE, letter, Point(right, -row)),
            field(FieldKind.VALUE, name, Point(right, row)),
            field(FieldKind.FOOTPRINT, if (footprint.isEmpty()) "" else "$NAME:$footprint", Point.ZERO, isVisible = false),
            field(FieldKind.DATASHEET, "", Point.ZERO, isVisible = false),
        ),
        items = items,
    )

    private fun field(kind: FieldKind, text: String, at: Point, isVisible: Boolean = true) = Field(
        kind,
        kind.fixedName.orEmpty(),
        StyledText(text, NewOnSheet.PLAIN.copy(horizontal = HorizontalAlign.LEFT)),
        at,
        isVisible = isVisible,
    )

    private fun at(x: Int, y: Int) = Point(x * STEP, y * STEP)

    private class Shape(val figure: Figure, val isBody: Boolean = false) {
        val corners: List<Point> get() = when (figure) {
            is Figure.Segment -> listOf(figure.start, figure.end)
            is Figure.Rectangle -> listOf(figure.start, figure.end)
            is Figure.Circle -> listOf(figure.center, figure.edge)
            is Figure.Arc -> listOf(figure.start, figure.mid, figure.end)
            else -> emptyList()
        }
    }

    /** A symbol in a few words: what is drawn, in steps of 0.254 mm from its middle, and its pins. */
    private class Sketch(
        val name: String,
        val letter: String,
        val keywords: String,
        val drawing: String,
        val pins: String,
        val footprint: String = "",
        val filters: List<String> = CHIPS,
    ) {
        /** Lines `L x y x y`, boxes `R`, circles `C x y radius` and arcs `A` through three points. */
        val shapes: List<Shape> get() = drawing.split(';').flatMap { text ->
            val words = text.trim().split(' ')
            val numbers = words.drop(1).map { it.toInt() }
            val points = numbers.chunked(2).filter { it.size == 2 }.map { (x, y) -> at(x, y) }
            when (words[0]) {
                "R" -> listOf(Shape(Figure.Rectangle(points[0], points[1]), isBody = true))
                "C" -> listOf(Shape(Figure.Circle(points[0], points[0] + Point(numbers[2] * STEP, 0)), isBody = true))
                "A" -> listOf(Shape(Figure.Arc.through(points[0], points[1], points[2])))
                else -> points.zipWithNext { from, to -> Shape(Figure.Segment(from, to)) }
            }
        }
    }

    /** Ten thousandths of an inch. */
    private const val STEP = 2540
    private const val BESIDE = 5
    private const val TEXT_ROW = 5
    private const val ROW = 10
    private const val CONNECTOR = 5
    private const val LONG_PIN = 15
    private val ROWS_OF_ONE = listOf(2, 3, 4, 6, 8, 10)
    private val ROWS_OF_TWO = listOf(3, 5, 10, 20)
    private val INPUTS = setOf("B", "G")
    private val WAYS = mapOf('U' to PinDirection.UP, 'D' to PinDirection.DOWN, 'L' to PinDirection.LEFT, 'R' to PinDirection.RIGHT)

    private val CHIPS = listOf("0*", "1*", "2*")
    private val TRANSISTORS = listOf("SOT-23")
    private const val UPRIGHT = "1 1 0 -15 D5; 2 2 0 15 U5"
    private const val TALL = "1 1 0 -15 D13; 2 2 0 15 U13"
    private const val DIODE = "L -5 5 -5 -5 5 0 -5 5"
    private const val DIODE_PINS = "1 K 15 0 L10; 2 A -15 0 R10"
    private const val LIGHT = "L 0 -8 5 -13; L 5 -13 3 -12; L 5 -13 4 -11; L 5 -7 10 -12; L 10 -12 8 -11; L 10 -12 9 -10"

    private const val BIPOLAR = "C 5 0 11; L 2 -7 2 7; L 2 3 10 8; L 2 -3 10 -8"
    private const val BIPOLAR_PINS = "1 B -20 0 R22; 2 E 10 20 U12; 3 C 10 -20 D12"
    private const val FIELD_EFFECT =
        "C 6 0 11; L 1 -7 1 7; L 3 -8 3 -5; L 3 -2 3 2; L 3 5 3 8; L 3 -7 10 -7; L 3 7 10 7; L 3 0 10 0 10 7"
    private const val FIELD_EFFECT_PINS = "1 G -20 0 R21; 2 S 10 20 U13; 3 D 10 -20 D13"

    private val DRAWN = listOf(
        Sketch("Resistor", "R", "resistor", "R -4 -10 4 10", UPRIGHT, "0603"),
        Sketch("Capacitor", "C", "capacitor", "L -8 -2 8 -2; L -8 2 8 2", TALL, "0603"),
        Sketch(
            "Capacitor with polarity",
            "C",
            "capacitor electrolytic tantalum",
            "R -8 -3 8 -1; L -8 2 8 2; L -7 -7 -3 -7; L -5 -9 -5 -5",
            "1 + 0 -15 D12; 2 - 0 15 U13",
            "1206",
        ),
        Sketch(
            "Inductor",
            "L",
            "inductor coil",
            "A 0 -10 3 -8 0 -5; A 0 -5 3 -3 0 0; A 0 0 3 3 0 5; A 0 5 3 8 0 10",
            UPRIGHT,
            "0805",
        ),
        Sketch("Ferrite bead", "FB", "ferrite inductor", "R -5 -7 5 7; L -7 4 7 -4", "1 1 0 -15 D8; 2 2 0 15 U8", "0603"),
        Sketch("Fuse", "F", "fuse", "R -3 -10 3 10; L 0 -10 0 10", UPRIGHT, "1206"),
        Sketch("Diode", "D", "diode", "$DIODE; L 5 -5 5 5", DIODE_PINS, "0603"),
        Sketch("Schottky diode", "D", "diode", "$DIODE; L 3 -4 3 -5 5 -5 5 5 7 5 7 4", DIODE_PINS, "0603"),
        Sketch("Zener diode", "D", "diode", "$DIODE; L 3 -5 5 -5 5 5 7 5", DIODE_PINS, "0603"),
        Sketch("Light", "D", "light LED diode", "$DIODE; L 5 -5 5 5; $LIGHT", DIODE_PINS, "0603"),
        Sketch(
            "Crystal",
            "Y",
            "crystal resonator",
            "R -4 -9 4 9; L -8 -7 -8 7; L 8 -7 8 7",
            "1 1 -15 0 R7; 2 2 15 0 L7",
            filters = listOf("Crystal*"),
        ),
        Sketch("NPN transistor", "Q", "transistor bipolar", "$BIPOLAR; L 10 8 6 8; L 10 8 8 4", BIPOLAR_PINS, "SOT-23", TRANSISTORS),
        Sketch("PNP transistor", "Q", "transistor bipolar", "$BIPOLAR; L 4 4 8 4; L 4 4 6 8", BIPOLAR_PINS, "SOT-23", TRANSISTORS),
        Sketch("N-channel MOSFET", "Q", "transistor MOSFET", "$FIELD_EFFECT; L 7 -2 3 0 7 2", FIELD_EFFECT_PINS, "SOT-23", TRANSISTORS),
        Sketch("P-channel MOSFET", "Q", "transistor MOSFET", "$FIELD_EFFECT; L 6 -2 10 0 6 2", FIELD_EFFECT_PINS, "SOT-23", TRANSISTORS),
        Sketch(
            "Button",
            "SW",
            "button switch",
            "C -8 0 2; C 8 0 2; L -10 -5 10 -5; L 0 -5 0 -12",
            "1 1 -20 0 R10; 2 2 20 0 L10",
            filters = listOf("SW*"),
        ),
    )
}
