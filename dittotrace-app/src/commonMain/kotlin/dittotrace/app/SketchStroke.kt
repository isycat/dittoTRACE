package dittotrace.app

import dittotrace.app.sketch.SketchSize
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A size of what is drawn now, [on] the view how it is drawn there. The [value] is in millimetres or degrees. It [isTyped] where the next
 * place can be told by it.
 */
internal class DrawnSize(
    val name: String,
    val value: Double,
    val isAngle: Boolean = false,
    val isTyped: Boolean = true,
    val on: (OnView) -> SketchSize,
)

/** The sizes of what [kind] draws that has [places] already. */
internal class SketchStroke(private val kind: SketchKind, private val places: List<Point>) {
    /** Whether the next place comes level with the last one, or straight over it. A line stays where it is drawn, and is levelled after. */
    val isLevelled: Boolean get() = kind == SketchKind.AREA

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
    fun sizes(to: Point, figure: Figure?): List<DrawnSize> {
        val from = places.lastOrNull() ?: return emptyList()
        val isFirst = places.size == 1
        return when (kind) {
            SketchKind.DIMENSION, SketchKind.TRIM, SketchKind.FILLET, SketchKind.CHAMFER, SketchKind.OFFSET -> emptyList()
            SketchKind.TANGENT_ARC -> listOf(length("Length", from, to, isTyped = false))
            SketchKind.LINE, SketchKind.AREA -> listOf(length("Length", from, to), turn(from, to))
            SketchKind.RECTANGLE -> sides(from, to)
            SketchKind.MIDDLE_RECTANGLE -> sides(Point(2 * from.x - to.x, 2 * from.y - to.y), to)
            SketchKind.CIRCLE -> listOf(radius(from, to))
            SketchKind.ARC -> listOf(if (isFirst) radius(from, to) else radius(places.first(), from, isTyped = false))
            SketchKind.ARC_THROUGH -> if (isFirst) emptyList() else listOf(radius((figure as? Figure.Arc)?.center ?: to, to))
            SketchKind.SLOT -> listOf(if (isFirst) length("Length", from, to) else across(to))
        }
    }

    private fun length(name: String, from: Point, to: Point, side: Pair<Double, Double>? = null, isTyped: Boolean = true): DrawnSize {
        val long = from.distance(to) / FlatEye.BOARD_UNITS
        return DrawnSize(name, long, isTyped = isTyped) { SketchSize.Span(it.at(from), it.at(to), side?.let(it::way), lengthWords(long)) }
    }

    private fun radius(centre: Point, to: Point, isTyped: Boolean = true): DrawnSize {
        val long = centre.distance(to) / FlatEye.BOARD_UNITS
        return DrawnSize("Radius", long, isTyped = isTyped) { SketchSize.Radius(it.at(centre), it.at(to), "R ${lengthWords(long)}") }
    }

    /** How a line lies, from the level to it. */
    private fun turn(from: Point, to: Point): DrawnSize {
        val degrees = from.degreesTo(to)
        val reach = from.distance(to) / 2
        val arc = (0..TURN_STEPS).map { from.at(degrees * it / TURN_STEPS, reach) }
        return DrawnSize("Angle", degrees, isAngle = true) { view ->
            SketchSize.Angle(
                view.at(from),
                arc.map(view::at),
                listOf(0.0, degrees).map {
                    view.at(from.at(it, reach * ARM_REACH))
                },
                angleWords(degrees),
            )
        }
    }

    /** The width and the height of a rectangle from [corner] to [to], each outside of it. */
    private fun sides(corner: Point, to: Point): List<DrawnSize> {
        val turn = Point(to.x, corner.y)
        return listOf(
            length("Width", corner, turn, 0.0 to if (corner.y <= to.y) -1.0 else 1.0),
            length("Height", turn, to, (if (to.x >= corner.x) 1.0 else -1.0) to 0.0),
        )
    }

    /** The width of a slot, square across it through [to]. */
    private fun across(to: Point): DrawnSize {
        val off = off(to)
        val foot = to.besides(places.first(), places.last(), -off)
        return length("Width", foot.besides(places.first(), places.last(), -off), to)
    }

    private companion object {
        const val TURN_STEPS = 32
    }
}
