package dittotrace.app

import dittotrace.drawing.Figure
import dittotrace.drawing.Fill
import dittotrace.drawing.Graphic
import dittotrace.geometry.Point
import dittotrace.schematic.LibraryGraphic
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.PinDirection
import dittotrace.schematic.PinType

/**
 * A chip in a few words: its [pins] as `number name` with a `-` where none is, those left, right, above and below of its box in this
 * order, each from the top or the left.
 */
internal class UsualChip(val name: String, val footprint: String, val keywords: String, private val pins: List<String>) {
    /** The box and the pins. */
    val items get() = listOf(box()) + pins.zip(SIDES).flatMap { (pins, direction) -> side(pins, direction) }

    /** Where texts stand beside it. */
    val rightEdge: Int get() = HALF_WIDTH

    /** Above the box. */
    val textRow: Int get() = halfHeight + PIN / 2

    private val rows = pins.take(2).maxOf { it.split(';').size }
    private val halfHeight = (rows + 1) / 2 * PIN + PIN

    private fun box() = LibraryGraphic(
        Graphic(Figure.Rectangle(Point(-HALF_WIDTH, -halfHeight), Point(HALF_WIDTH, halfHeight)), fill = Fill(Fill.Kind.BACKGROUND)),
    )

    private fun side(pins: String, direction: PinDirection): List<LibraryPin> {
        val all = pins.split(';').map { it.trim() }
        return all.mapIndexedNotNull { i, pin ->
            if (pin == NONE) return@mapIndexedNotNull null
            val (number, name) = pin.split(' ')
            val along = (i - all.size / 2) * PIN
            val at = when (direction) {
                PinDirection.RIGHT -> Point(-HALF_WIDTH - PIN, along)
                PinDirection.LEFT -> Point(HALF_WIDTH + PIN, along)
                PinDirection.DOWN -> Point(along, -halfHeight - PIN)
                PinDirection.UP -> Point(along, halfHeight + PIN)
            }
            LibraryPin(number, name, typeOf(name), at = at, direction = direction, length = PIN)
        }
    }

    private fun typeOf(name: String) = when (name) {
        in POWER -> PinType.POWER_INPUT
        in INPUTS -> PinType.INPUT
        in OUTPUTS -> PinType.OUTPUT
        in PASSIVE -> PinType.PASSIVE
        else -> PinType.BIDIRECTIONAL
    }

    companion object {
        /** A tenth of an inch: how long pins are, and how far from each other. */
        private const val PIN = 25_400
        private const val HALF_WIDTH = 3 * PIN
        private const val NONE = "-"
        private val SIDES = listOf(PinDirection.RIGHT, PinDirection.LEFT, PinDirection.DOWN, PinDirection.UP)
        private val POWER = setOf("VCC", "VDD", "GND")
        private val INPUTS = setOf("TRIG", "THR", "RESET")
        private val OUTPUTS = setOf("OUT")
        private val PASSIVE = setOf("DIS", "CTRL")

        val ALL = listOf(
            UsualChip(
                "Timer 555",
                "SOIC-8",
                "timer 555 oscillator NE555",
                listOf("7 DIS; 6 THR; 2 TRIG", "3 OUT; -; 5 CTRL", "4 RESET; -; 8 VCC", "1 GND"),
            ),
            UsualChip(
                "ATtiny1614",
                "SOIC-14",
                "microcontroller AVR controller",
                listOf(
                    "10 PA0; 11 PA1; 12 PA2; 13 PA3; 2 PA4; 3 PA5; 4 PA6; 5 PA7",
                    "9 PB0; 8 PB1; 7 PB2; 6 PB3",
                    "1 VDD",
                    "14 GND",
                ),
            ),
        )
    }
}
