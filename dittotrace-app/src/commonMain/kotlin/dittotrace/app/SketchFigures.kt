package dittotrace.app

import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.geometry.corners
import dittotrace.geometry.toList
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What is drawn by pressing places, one after the other, as in a sketch of dittoCAD. */
internal enum class SketchKind(val places: Int?) {
    /** Goes on from the end of each line to the next. */
    LINE(null),

    /** Its centre, where it starts, and where it ends, against the clock from there. */
    ARC(THREE),

    /** Its ends, and then a place on it. */
    ARC_THROUGH(THREE),

    /** The end of a line or an arc, from which it leaves smoothly, and where it ends. */
    TANGENT_ARC(2),

    /** Two corners across from each other. */
    RECTANGLE(2),

    /** Its middle and a corner. */
    MIDDLE_RECTANGLE(2),

    /** Its middle and a place on it. */
    CIRCLE(2),

    /** The middles of its round ends, and a place on its side. */
    SLOT(THREE),

    /** The corners around an area. A press on the first one closes it. */
    AREA(null),

    /** What is measured, and where that is written. */
    DIMENSION(THREE),

    /** Draws nothing, but takes pieces of curves away. */
    TRIM(0),

    /** Rounds the corner that is pressed, where two lines meet. */
    FILLET(0),

    /** Cuts that corner off. */
    CHAMFER(0),

    /** Draws the curve that is pressed again beside it, with all that is joined to it. */
    OFFSET(0),
    ;

    /** Whether it takes no places, but changes what a press is on. */
    val isReshaping: Boolean get() = places == 0
}

/**
 * The figures that this draws by [places], of which the last may be that of the pointer; none where they are too few or lie wrong. A
 * tangent arc leaves its first place in the direction [way], in radians.
 */
internal fun SketchKind.figures(places: List<Point>, way: Double = 0.0): List<Figure> {
    val from = places.firstOrNull() ?: return emptyList()
    val to = places.last()
    if (places.size < 2 || (places.size == 2 && from == to)) return emptyList()
    return when (this) {
        SketchKind.LINE -> listOf(Figure.Segment(from, to))
        SketchKind.ARC -> listOfNotNull(if (places.size == 2) Figure.Segment(from, to) else arcAbout(from, places[1], to))
        SketchKind.TANGENT_ARC -> listOfNotNull(arcLeaving(from, way, to))
        SketchKind.ARC_THROUGH -> listOf(
            if (places.size ==
                2
            ) {
                Figure.Segment(from, to)
            } else {
                arcThrough(from, to, places[1]) ?: Figure.Segment(from, places[1])
            },
        )
        SketchKind.RECTANGLE -> sides(from, to)
        SketchKind.MIDDLE_RECTANGLE -> listOfNotNull(rectangle(Point(2 * from.x - to.x, 2 * from.y - to.y), to))
        SketchKind.CIRCLE -> listOf(Figure.Circle(from, to))
        SketchKind.SLOT -> if (places.size == 2) listOf(Figure.Segment(from, to)) else slot(from, places[1], to)
        SketchKind.AREA, SketchKind.DIMENSION, SketchKind.TRIM, SketchKind.FILLET, SketchKind.CHAMFER, SketchKind.OFFSET -> emptyList()
    }
}

/** The four lines around the box from [a] to [b], one after the other, the first level. */
private fun sides(a: Point, b: Point): List<Figure.Segment> = if (a.x == b.x || a.y == b.y) {
    emptyList()
} else {
    val corners = listOf(a, Point(b.x, a.y), b, Point(a.x, b.y))
    corners.indices.map { Figure.Segment(corners[it], corners[(it + 1) % corners.size]) }
}

private fun rectangle(a: Point, b: Point): Figure.Rectangle? =
    Figure.Rectangle(Point(minOf(a.x, b.x), minOf(a.y, b.y)), Point(maxOf(a.x, b.x), maxOf(a.y, b.y))).takeIf { a.x != b.x && a.y != b.y }

/** The arc about [center] from [start] against the clock to the direction of [end], or null where that comes to nothing. */
private fun arcAbout(center: Point, start: Point, end: Point): Figure.Arc? {
    val radius = center.distance(start)
    val (from, to) = center.degreesTo(start) to center.degreesTo(end)
    val sweep = (to - from).mod(2 * HALF_TURN)
    if (radius < 1 || sweep == 0.0) return null
    return arcThrough(start, center.at(from + sweep / 2, radius), center.at(to, radius))
}

/** The arc from [start], which it leaves in the direction [way], to [end]; null where that lies straight on. */
private fun arcLeaving(start: Point, way: Double, end: Point): Figure.Arc? {
    val turn = (start.angleTo(end) - way + PI).mod(FULL_TURN) - PI
    val chord = start.distance(end)
    // The angle at the start is half of what the arc turns by, and its middle is seen from there at a quarter of it.
    if (chord == 0.0 || abs(sin(turn)) <= IN_LINE) return null
    val length = chord / 2 / cos(turn / 2)
    val angle = way + turn / 2
    val middle = Point((start.x + length * cos(angle)).roundToInt(), (start.y + length * sin(angle)).roundToInt())
    return arcThrough(start, middle, end)
}

/** Up to this much of its chord aside, a tangent arc is a line. */
private const val IN_LINE = 1e-6

/** The arc between [start] and [end] through [through], or null where they are in line. */
private fun arcThrough(start: Point, through: Point, end: Point): Figure.Arc? = NewInFootprint.arc(start, end, through)

/** How far [side] is from the line through [from] and [to], with a sign for the side it is on. */
internal fun offLine(from: Point, to: Point, side: Point): Double {
    val length = from.distance(to).takeIf { it > 0 } ?: return 0.0
    return ((to.x - from.x).toDouble() * (side.y - from.y) - (to.y - from.y).toDouble() * (side.x - from.x)) / length
}

/** [from] moved [off] square to the line from there to [to], to the side where [offLine] is positive. */
internal fun Point.besides(from: Point, to: Point, off: Double): Point {
    val length = from.distance(to).takeIf { it > 0 } ?: return this
    return Point((x - (to.y - from.y) / length * off).roundToInt(), (y + (to.x - from.x) / length * off).roundToInt())
}

/** Its two sides and then its two round ends, around [first] and [second]. */
private fun slot(first: Point, second: Point, side: Point): List<Figure> {
    val half = abs(offLine(first, second, side)).takeIf { it >= 1.0 } ?: return listOf(Figure.Segment(first, second))
    val (nearLeft, farLeft) = first.besides(first, second, half) to second.besides(first, second, half)
    val (nearRight, farRight) = first.besides(first, second, -half) to second.besides(first, second, -half)
    val (nearTip, farTip) = first.towards(second, -half) to second.towards(first, -half)
    return listOfNotNull(
        Figure.Segment(nearLeft, farLeft),
        Figure.Segment(farRight, nearRight),
        NewInFootprint.arc(nearLeft, nearRight, nearTip),
        NewInFootprint.arc(farLeft, farRight, farTip),
    )
}

/** [aim] moved so that a circle of [radius] goes through [a], [b] and there; null where no such circle does. */
internal fun throughAtRadius(a: Point, b: Point, aim: Point, radius: Double): Point? {
    val half = a.distance(b) / 2
    if (half == 0.0 || radius < half) return null
    val middle = a.halfwayTo(b)
    val away = offLine(a, b, aim)
    val offset = sqrt((radius - half) * (radius + half))
    val rise = if (abs(away) > half) radius + offset else half * half / (radius + offset)
    return middle.besides(a, b, if (away < 0) -rise else rise)
}

/** A line along this figure, closed where it is. */
internal fun Figure.path(): List<Point> = when (this) {
    is Figure.Segment -> listOf(start, end)
    is Figure.Rectangle -> box.corners().toList().let { it + it.first() }
    is Figure.Circle -> turns(center, radius.toDouble(), center.angleTo(edge), FULL_TURN)
    is Figure.Arc -> {
        fun turnTo(p: Point) = (center.angleTo(p) - center.angleTo(start)).mod(FULL_TURN)
        val sweep = if (turnTo(mid) <= turnTo(end)) turnTo(end) else turnTo(end) - FULL_TURN
        turns(center, radius.toDouble(), center.angleTo(start), sweep)
    }
    is Figure.Polygon -> line.points.toList().let { if (it.isEmpty()) it else it + it.first() }
    is Figure.Bezier -> (0..STEPS).map { step -> along(step.toDouble() / STEPS) }
    is Figure.Ellipse -> emptyList()
}

private fun turns(center: Point, radius: Double, from: Double, sweep: Double): List<Point> = (0..STEPS).map { step ->
    val angle = from + sweep * step / STEPS
    Point((center.x + radius * cos(angle)).roundToInt(), (center.y + radius * sin(angle)).roundToInt())
}

private fun Figure.Bezier.along(t: Double): Point {
    val s = 1 - t
    fun at(a: Int, b: Int, c: Int, d: Int) = (s * s * s * a + THREE * s * s * t * b + THREE * s * t * t * c + t * t * t * d).roundToInt()
    return Point(at(start.x, startControl.x, endControl.x, end.x), at(start.y, startControl.y, endControl.y, end.y))
}

/** The angle from [this] to [other] in degrees as they are said: against the clock from the right, from 0 up to 360. */
internal fun Point.degreesTo(other: Point): Double = (-angleTo(other) * HALF_TURN / PI).mod(2 * HALF_TURN)

/** The place [length] from here in the direction of [degrees], as [degreesTo] has them. */
internal fun Point.at(degrees: Double, length: Double): Point {
    val angle = -degrees * PI / HALF_TURN
    return Point((x + length * cos(angle)).roundToInt(), (y + length * sin(angle)).roundToInt())
}

private const val HALF_TURN = 180.0
private const val STEPS = 64

private const val THREE = 3
