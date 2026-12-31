package dittotrace.app

import com.isycat.compose.ditto.SketchSize
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Kind
import dittotrace.board.constraints.gapBetween
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.geometry.rounded
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/** Which size it is: that of the constraint [tie], or what the shape [measured] measures without one, on that [side]. */
internal data class SizeKey(val tie: Uuid?, val measured: Uuid?, val side: ShapeTie? = null)

/** A size of what is drawn, in millimetres or degrees, and [on] the view how it is drawn there. */
internal class SceneSize(
    val key: SizeKey?,
    val value: Double,
    val word: String,
    val isAngle: Boolean = false,
    val on: (OnView) -> SketchSize,
)

/** Every size that this shows: its dimensions, and what each line, circle and arc measures that has none. */
internal fun SketchScene.sizes(): List<SceneSize> {
    val held = ties.mapNotNull { tie -> (heldSideOf(tie) ?: sizeOf(tie))?.let { tie to it } }
    val sized = held.flatMapTo(HashSet()) { (tie, _) -> sizedBy(tie) }
    val lines = shapes.filter { it.figure is Figure.Segment }
    val measured = shapes.filter { it.id !in sized }
    val shown = lines.filter { it.id in sized }.toMutableList()
    val lengths = measured.filter { it.figure is Figure.Segment }.filter { line ->
        shown.none { repeats(line.id, it.id) }.also { shown += line }
    }
    return held.map { it.second } +
        lengths.mapNotNull { line -> (line.figure as Figure.Segment).let { length(SizeKey(null, line.id), it.start, it.end) } } +
        measured.mapNotNull { shape -> radius(SizeKey(null, shape.id), shape.figure) } +
        shapes.flatMap(::sidesOf)
}

/** The width and the height of a rectangle, as far as nothing holds them. */
private fun SketchScene.sidesOf(shape: BoardShape): List<SceneSize> = listOf(ShapeTie.WIDTH, ShapeTie.HEIGHT)
    .filter { side -> shape.figure is Figure.Rectangle && ties.none { it.holds(shape, side) } }
    .mapNotNull { side -> side(SizeKey(null, shape.id, side), shape, side) }

/** The side of a rectangle that [tie] holds, or null where it holds something else. */
private fun SketchScene.heldSideOf(tie: Constraint): SceneSize? =
    shapes.filter { it.figure is Figure.Rectangle }.firstNotNullOfOrNull { shape ->
        listOf(ShapeTie.WIDTH, ShapeTie.HEIGHT).find { tie.holds(shape, it) }?.let { side(SizeKey(tie.id, null), shape, it) }
    }

/** The size of a [side] of the rectangle [shape], outside of it: the width over it, the height right of it. */
private fun SketchScene.side(key: SizeKey, shape: BoardShape, side: ShapeTie): SceneSize? {
    val (a, b) = shape.corners(side).map { placeOf(it) ?: return null }
    val isWidth = side == ShapeTie.WIDTH
    return length(key, a, b, if (isWidth) ABOVE else RIGHT, if (isWidth) "Width" else "Height")
}

/** The curves that [tie] gives a size. */
private fun SketchScene.sizedBy(tie: Constraint): List<Uuid> = when {
    tie.kind == Kind.FIXED_RADIUS || (tie.kind == Kind.FIXED_LENGTH && tie.members.size == 1) -> tie.members.map { it.id }
    tie.kind == Kind.FIXED_LENGTH -> endsOf(tie)?.let { (a, b) ->
        shapes.filter { shape -> (shape.figure as? Figure.Segment)?.let { setOf(it.start, it.end) == setOf(a, b) } == true }.map { it.id }
    }.orEmpty()
    else -> emptyList()
}

/** Whether both lines are held level, or both upright, and are as long, as the sides of a rectangle across from each other. */
private fun SketchScene.repeats(line: Uuid, other: Uuid): Boolean {
    fun heldAs(id: Uuid) =
        ties.find { tie -> (tie.kind == Kind.HORIZONTAL || tie.kind == Kind.VERTICAL) && tie.members.any { it.id == id } }?.kind
    fun long(id: Uuid) = (shape(id)?.figure as Figure.Segment).let { it.start.distance(it.end) }
    val held = heldAs(line) ?: return false
    return held == heldAs(other) && abs(long(line) - long(other)) <= SAME
}

private fun SketchScene.endsOf(tie: Constraint): Pair<Point, Point>? {
    val line = tie.members.singleOrNull()?.let { shape(it.id)?.figure as? Figure.Segment }
    if (line != null) return line.start to line.end
    val ends = tie.members.mapNotNull(::placeOf)
    return if (ends.size == 2) ends[0] to ends[1] else null
}

private fun SketchScene.sizeOf(tie: Constraint): SceneSize? {
    val key = SizeKey(tie.id, null)
    return when (tie.kind) {
        Kind.FIXED_LENGTH -> if (tie.isGap) {
            gap(key, tie)
        } else {
            endsOf(tie)?.let { (a, b) ->
                // Between the two ends of one line it is the distance across or down, which stands below or at the left.
                length(
                    key,
                    a,
                    b,
                    if (tie.members.size == 1 || tie.members[0].id != tie.members[1].id) {
                        null
                    } else if (a.y == b.y) {
                        BELOW
                    } else if (a.x == b.x) {
                        LEFT
                    } else {
                        null
                    },
                )
            }
        }
        Kind.HORIZONTAL_DISTANCE -> endsOf(tie)?.let { (a, b) -> length(key, a, Point(b.x, a.y), BELOW, "Across") }
        Kind.VERTICAL_DISTANCE -> endsOf(tie)?.let { (a, b) -> length(key, a, Point(a.x, b.y), LEFT, "Up") }
        // One size for all that were drawn together, from the curve itself to its copy.
        Kind.OFFSET -> if (board.offsetsWith(tie).first().id == tie.id) gap(key, tie, "Offset", tie.members.reversed()) else null
        Kind.FIXED_RADIUS -> tie.members.firstNotNullOfOrNull { shape(it.id) }?.let { radius(key, it.figure) }
        Kind.ANGULAR_DIMENSION -> angle(key, tie)
        else -> null
    }
}

/** How far something is from a whole line or circle. */
private fun SketchScene.gap(
    key: SizeKey,
    tie: Constraint,
    word: String = "Distance",
    members: List<Constraint.Member> = tie.members,
): SceneSize? = board.gapBetween(members[0], members[1])?.let { (a, b) ->
    length(key, a.rounded(), b.rounded(), word = word)
}

private fun SketchScene.length(
    key: SizeKey,
    a: Point,
    b: Point,
    beside: Pair<Double, Double>? = null,
    word: String = "Length",
): SceneSize? {
    if (a == b) return null
    val long = a.distance(b) / FlatEye.BOARD_UNITS
    val (x, y) = (b.y - a.y).toDouble() to (a.x - b.x).toDouble()
    val isOutward = x * (a.x - middle.x) + y * (a.y - middle.y) >= 0
    val side = beside ?: if (isOutward) x to y else -x to -y
    val words = lengthWords(long)
    return SceneSize(key, long, word) { SketchSize.Span(it.at(a), it.at(b), it.way(side), words, key) }
}

private fun radius(key: SizeKey, figure: Figure): SceneSize? {
    val centre = figure.middle ?: return null
    val round = figure.roundness / FlatEye.BOARD_UNITS
    val reach = figure.roundness * HALF_ROOT
    val rim = Point((centre.x + reach).toInt(), (centre.y - reach).toInt())
    val words = "R " + lengthWords(round)
    return SceneSize(key, round, "Radius") { SketchSize.Radius(it.at(centre), it.at(rim), words, key) }
}

/** The radius of a circle or an arc, in the board's units. */
internal val Figure.roundness: Double
    get() = when (this) {
        is Figure.Circle -> center.distance(edge)
        is Figure.Arc -> center.distance(start)
        else -> 0.0
    }

/** An angle between two lines, where they or their extensions meet. */
private fun SketchScene.angle(key: SizeKey, tie: Constraint): SceneSize? {
    val (a, b) = tie.members.mapNotNull { shape(it.id)?.figure as? Figure.Segment }.takeIf { it.size == 2 } ?: return null
    val vertex = crossing(a, b) ?: return null
    fun arm(line: Figure.Segment) = if (vertex.distance(line.start) > vertex.distance(line.end)) line.start else line.end
    val (first, second) = arm(a) to arm(b)
    val reach = minOf(vertex.distance(first), vertex.distance(second)) * ARC_REACH
    val from = vertex.angleTo(first)
    val turn = (vertex.angleTo(second) - from + PI).mod(FULL_TURN) - PI
    val arc = (0..ARC_STEPS).map { vertex.along(from + turn * it / ARC_STEPS, reach) }
    val degrees = abs(turn) * HALF_TURN / PI
    val arms = listOf(from, from + turn).map { vertex.along(it, reach * ARM_REACH) }
    val words = angleWords(degrees)
    return SceneSize(key, degrees, "Angle", isAngle = true) { view ->
        SketchSize.Angle(view.at(vertex), arc.map(view::at), arms.map(view::at), words, key)
    }
}

private fun crossing(a: Figure.Segment, b: Figure.Segment): Point? {
    val (ax, ay) = (a.end.x - a.start.x).toDouble() to (a.end.y - a.start.y).toDouble()
    val (bx, by) = (b.end.x - b.start.x).toDouble() to (b.end.y - b.start.y).toDouble()
    val across = ax * by - ay * bx
    if (abs(across) <= SAME * hypot(ax, ay)) return null
    val share = ((b.start.x - a.start.x) * by - (b.start.y - a.start.y) * bx) / across
    return Point((a.start.x + ax * share).toInt(), (a.start.y + ay * share).toInt())
}

internal fun Point.along(angle: Double, length: Double): Point =
    Point((x + kotlin.math.cos(angle) * length).toInt(), (y + kotlin.math.sin(angle) * length).toInt())

/** A length on the drawing: in millimetres without saying so, with four places at most. */
internal fun lengthWords(millimetres: Double): String = placesOf(millimetres)

internal fun angleWords(degrees: Double): String = placesOf(degrees) + "\u00b0"

private fun placesOf(value: Double): String {
    val whole = kotlin.math.round(abs(value) * PLACES).toLong()
    val rest = (whole % PLACES).toString().padStart(FOUR, '0').trimEnd('0')
    val sign = if (value < 0 && whole != 0L) "-" else ""
    return sign + (whole / PLACES) + if (rest.isEmpty()) "" else ".$rest"
}

private val BELOW = 0.0 to 1.0
private val LEFT = -1.0 to 0.0
private val ABOVE = 0.0 to -1.0
private val RIGHT = 1.0 to 0.0
private const val PLACES = 10_000L
private const val FOUR = 4

/** Lengths up to so many nanometres apart are the same. */
private const val SAME = 2.0
private const val HALF_ROOT = 0.7071067811865476
private const val HALF_TURN = 180.0

/** An angle's arc is this share of its shorter arm away, and drawn in so many steps. */
private const val ARC_REACH = 0.4
private const val ARC_STEPS = 32

/** The lines to the ends of an angle's arc go on past it. */
internal const val ARM_REACH = 1.5
