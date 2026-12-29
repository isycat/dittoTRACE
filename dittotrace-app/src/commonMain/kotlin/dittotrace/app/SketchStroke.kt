package dittotrace.app

import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import kotlin.math.abs
import kotlin.math.roundToInt

/** A number that shows while something is drawn, and can be typed: the [value] is in millimetres or degrees. It stands off [at], away from [clearOf]. */
internal data class SketchSize(val name: String, val value: Double, val at: Point, val clearOf: Point, val isAngle: Boolean = false)

/** The sizes of what [kind] draws that has [places] already, in lines that began at [chain]. */
internal class SketchStroke(private val kind: SketchKind, private val places: List<Point>, private val chain: Point?) {
    /** Whether the next place is where a line from the last one ends, which can be level or upright. */
    val isLevelled: Boolean get() = isLine || (kind == SketchKind.SLOT && places.size == 1)

    private val isLine: Boolean get() = kind == SketchKind.LINE || kind == SketchKind.AREA

    /** [aim], moved to where the sizes that were [typed] put it; null where they can't. */
    fun sized(aim: Point, typed: Typed): Point? {
        val from = places.last()
        val isFirst = places.size == 1
        return when (kind) {
            SketchKind.DIMENSION -> null
            SketchKind.RECTANGLE -> corner(aim, typed, 1.0)
            SketchKind.MIDDLE_RECTANGLE -> corner(aim, typed, 2.0)
            SketchKind.ARC_THROUGH -> if (isFirst) along(aim, typed) else typed[0]?.let { throughAtRadius(places[0], from, aim, it) }
            SketchKind.SLOT -> if (isFirst) {
                along(aim, typed)
            } else {
                typed[0]?.let {
                    from.besides(
                        places[0],
                        from,
                        if (off(aim) <
                            0
                        ) {
                            -it / 2
                        } else {
                            it / 2
                        },
                    )
                }
            }
            else -> along(aim, typed)
        }
    }

    private fun along(aim: Point, typed: Typed): Point =
        places.last().let { from -> from.at(typed[1] ?: from.degreesTo(aim), typed[0] ?: from.distance(aim)) }

    private fun corner(aim: Point, typed: Typed, parts: Double): Point {
        val from = places.last()
        fun way(index: Int, raw: Int) = typed[index]?.let { (if (raw < 0) -it else it) / parts }?.roundToInt() ?: raw
        return Point(from.x + way(0, aim.x - from.x), from.y + way(1, aim.y - from.y))
    }

    /** How far [at] is beside the line between the first two places. */
    private fun off(at: Point): Double = offLine(places.first(), places.last(), at)

    /** The sizes that show while the next place is at [to], where the drawn thing is [figure]. */
    fun sizes(to: Point, figure: Figure?): List<SketchSize> {
        val from = places.lastOrNull() ?: return emptyList()
        val isFirst = places.size == 1
        val radius = length("Radius", from.distance(to), to, from)
        val long = length("Length", from.distance(to), from.halfwayTo(to), besideLine(from, to))
        return when (kind) {
            SketchKind.DIMENSION, SketchKind.TANGENT_ARC -> emptyList()
            SketchKind.LINE, SketchKind.AREA -> listOf(long, SketchSize("Angle", from.degreesTo(to), to, from, isAngle = true))
            SketchKind.RECTANGLE, SketchKind.MIDDLE_RECTANGLE -> ofBox(figure as? Figure.Rectangle, to)
            SketchKind.CIRCLE -> listOf(radius)
            SketchKind.ARC -> if (isFirst) listOf(radius) else emptyList()
            SketchKind.ARC_THROUGH -> listOf(
                if (isFirst) long else length("Radius", (figure as? Figure.Arc)?.radius?.toDouble() ?: 0.0, to, middle),
            )
            SketchKind.SLOT -> listOf(if (isFirst) long else length("Width", 2 * abs(off(to)), to, middle))
        }
    }

    /** Halfway between the first two places. */
    private val middle: Point get() = places.first().halfwayTo(places.last())

    private fun length(name: String, length: Double, at: Point, clearOf: Point) =
        SketchSize(name, length / FlatEye.BOARD_UNITS, at, clearOf)

    private fun ofBox(rectangle: Figure.Rectangle?, to: Point): List<SketchSize> {
        val box = rectangle?.box ?: return listOf(length("Width", 0.0, to, to), length("Height", 0.0, to, to))
        return listOf(
            length("Width", box.width.toDouble(), Point(box.center.x, box.top), box.center),
            length("Height", box.height.toDouble(), Point(box.right, box.center.y), box.center),
        )
    }

    /** A place beside the middle of a line, on the side where the lines before it are, or else below it. */
    private fun besideLine(from: Point, to: Point): Point {
        val middle = from.halfwayTo(to)
        val one = middle.besides(from, to, FlatEye.BOARD_UNITS.toDouble())
        val side = chain?.let { offLine(from, to, it) } ?: 0.0
        return if (if (side == 0.0) one.y >= middle.y else side > 0) one else middle.besides(from, to, -FlatEye.BOARD_UNITS.toDouble())
    }
}
