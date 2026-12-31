package dittotrace.app

import dittotrace.drawing.Figure
import dittotrace.drawing.Fill
import dittotrace.drawing.Graphic
import dittotrace.drawing.HorizontalAlign
import dittotrace.drawing.StyledText
import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.schematic.Field
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibraryGraphic
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.PinDirection
import dittotrace.schematic.PinType
import dittotrace.schematic.PowerScope

/** The symbols for power that a design needs no library for. */
internal object PowerSymbols {
    /** What is offered before a design has names of its own. */
    val USUAL = listOf("GND", "+3V3", "+5V", "+12V", "VCC", "VBUS")

    /** The symbol that puts a wire on the net [name]: lines that get shorter below for a ground, and else a line above. */
    fun of(name: String): LibrarySymbol {
        val isGround = GROUNDS.any { name.contains(it, ignoreCase = true) }
        val lines = if (isGround) {
            listOf(Point.ZERO to Point(0, STEM)) +
                WIDTHS.mapIndexed { i, half -> Point(-half, STEM + i * GAP) to Point(half, STEM + i * GAP) }
        } else {
            listOf(Point.ZERO to Point(0, -STEM), Point(-WIDTHS[0], -STEM) to Point(WIDTHS[0], -STEM))
        }
        val pin = LibraryPin(
            number = "1",
            name = name,
            type = PinType.POWER_INPUT,
            direction = if (isGround) PinDirection.DOWN else PinDirection.UP,
            length = 0,
            isVisible = false,
        )
        val value = if (isGround) Point(0, STEM * 2 + GAP) else Point(0, -STEM - GAP * 2)
        return LibrarySymbol(
            id = LibraryId("power", name),
            fields = listOf(
                field(FieldKind.REFERENCE, "#PWR", value, isVisible = false),
                field(FieldKind.VALUE, name, value),
                field(FieldKind.FOOTPRINT, "", Point.ZERO, isVisible = false),
                field(FieldKind.DATASHEET, "", Point.ZERO, isVisible = false),
            ),
            items = lines.map { (from, to) -> LibraryGraphic(Graphic(Figure.Segment(from, to), fill = Fill.NONE)) } + pin,
            power = PowerScope.GLOBAL,
            showsPinNames = false,
            showsPinNumbers = false,
        )
    }

    private fun field(kind: FieldKind, text: String, at: Point, isVisible: Boolean = true) = Field(
        kind,
        kind.fixedName.orEmpty(),
        StyledText(text, NewOnSheet.PLAIN.copy(horizontal = HorizontalAlign.CENTER)),
        at,
        isVisible = isVisible,
    )

    private val GROUNDS = listOf("GND", "GROUND", "VSS", "EARTH")
    private const val STEM = PITCH
    private const val GAP = PITCH / 3
    private val WIDTHS = listOf(PITCH, PITCH * 2 / 3, PITCH / 3)
}
