package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Anchor
import dittotrace.board.constraints.anchorPoints
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.geometry.Segment
import dittotrace.model.Uuid
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** What the pointer comes to while something is drawn or pulled. */
internal enum class CaughtBy { END, MIDDLE, CENTRE, EDGE, ORIGIN, NOTHING }

/** A place that something drawn goes to: [on] what of the board it lies, and what it is level or upright with. */
internal data class Caught(
    val at: Point,
    val by: CaughtBy = CaughtBy.NOTHING,
    val on: Constraint.Member? = null,
    /** The place that it is level with or straight over. */
    val guide: Point? = null,
    /** Whether it lies on the grid or something else that is no drawing. */
    val isFree: Boolean = by == CaughtBy.NOTHING,
)

/** Finds the ends, middles, centres and edges of the drawn shapes on [board], but for those [except] some, which are [seen]. */
internal class SketchCatch(private val board: Board, private val except: Set<Uuid> = emptySet(), seen: (BoardItem) -> Boolean) {
    private val shapes: List<BoardShape> = board.all<BoardShape>().filter { it.id !in except && seen(it) }
    private val places: List<Caught> = shapes.flatMap { shape -> shape.anchorPoints().map { it.caught(shape) } + shape.middles() } +
        Caught(board.origin, CaughtBy.ORIGIN)

    /** What is at most [reach] from [at]: places before edges, and of each the nearest. */
    fun near(at: Point, reach: Double): Caught? = place(at, reach) ?: edge(at, reach)?.second

    private fun place(at: Point, reach: Double): Caught? = places.minByOrNull { it.at.distance(at) }?.takeIf { it.at.distance(at) <= reach }

    /** The shape whose edge is nearest to [at], and where it is. */
    fun edge(at: Point, reach: Double): Pair<BoardShape, Caught>? = shapes.mapNotNull { shape ->
        shape.figure.nearest(at)?.takeIf { it.distance(at) <= reach }?.let { shape to Caught(it, CaughtBy.EDGE, shape.asEdge()) }
    }.minByOrNull { (_, caught) -> caught.at.distance(at) }

    /** Where the edge under a place that is level with or straight over another crosses that line, to be on the one and as the other. */
    fun edgeAt(lined: Caught, reach: Double): Caught? {
        val guide = lined.guide ?: return null
        val shape = edge(lined.at, reach)?.first ?: return null
        val isLevel = guide.y == lined.at.y
        return shape.sides().firstNotNullOfOrNull { side -> side.crossing(guide, isLevel) }?.takeIf { it.distance(lined.at) <= 2 * reach }
            ?.let { Caught(it, CaughtBy.EDGE, Constraint.Member(shape.id).takeIf { shape.figure is Figure.Segment }, guide) }
    }

    private fun dittotrace.board.constraints.AnchorPoint.caught(shape: BoardShape) =
        Caught(at, if (anchor == Anchor.CENTER) CaughtBy.CENTRE else CaughtBy.END, of(shape))

    private fun BoardShape.middles(): List<Caught> = when (val figure = figure) {
        is Figure.Segment -> listOf(Caught(figure.start.halfwayTo(figure.end), CaughtBy.MIDDLE, asEdge()))
        is Figure.Rectangle -> sides().map { Caught(it.a.halfwayTo(it.b), CaughtBy.MIDDLE) } +
            Caught(figure.start.halfwayTo(figure.end), CaughtBy.CENTRE)
        else -> emptyList()
    }

    /** The shape as something that a place can stay on; nothing for one whose sides the board can't name. */
    private fun BoardShape.asEdge(): Constraint.Member? =
        Constraint.Member(id).takeIf { figure is Figure.Segment || figure is Figure.Circle || figure is Figure.Arc }
}

/** The straight sides of this shape: a line itself, and those of a rectangle or a polygon. */
internal fun BoardShape.sides(): List<Segment> = when (val figure = figure) {
    is Figure.Segment -> listOf(Segment(figure.start, figure.end))
    is Figure.Rectangle, is Figure.Polygon -> anchorPoints().map { it.at }.let { corners ->
        corners.indices.map { Segment(corners[it], corners[(it + 1) % corners.size]) }
    }
    else -> emptyList()
}

/** The place on the edge of this figure that is nearest to [at], or null where it has none that is told here. */
internal fun Figure.nearest(at: Point): Point? = when (this) {
    is Figure.Segment -> Segment(start, end).nearestPoint(at)
    is Figure.Circle -> center.towards(at, radius.toDouble())
    is Figure.Arc -> center.towards(at, radius.toDouble()).takeIf { isAlong(it) } ?: listOf(start, end).minBy { it.distance(at) }
    is Figure.Rectangle, is Figure.Polygon -> path().zipWithNext { a, b -> Segment(a, b).nearestPoint(at) }.minByOrNull { it.distance(at) }
    else -> null
}

/** Whether [p], which is on the circle of this arc, is on the arc itself. */
private fun Figure.Arc.isAlong(p: Point): Boolean {
    fun turnTo(q: Point) = (center.angleTo(q) - center.angleTo(start)).mod(FULL_TURN)
    val isForwards = turnTo(mid) <= turnTo(end)
    return if (isForwards) turnTo(p) <= turnTo(end) else turnTo(p) >= turnTo(end)
}

internal const val FULL_TURN = 2 * kotlin.math.PI

internal fun Point.distance(other: Point): Double = hypot((x - other.x).toDouble(), (y - other.y).toDouble())

/** The direction to [other] in radians, as x and y count. */
internal fun Point.angleTo(other: Point): Double = atan2((other.y - y).toDouble(), (other.x - x).toDouble())

internal fun Point.halfwayTo(other: Point) = Point(((x.toLong() + other.x) / 2).toInt(), ((y.toLong() + other.y) / 2).toInt())

/** The place [length] from here on the way to [other], or to the right where that is here. */
internal fun Point.towards(other: Point, length: Double): Point {
    val whole = distance(other)
    if (whole == 0.0) return Point((x + length).roundToInt(), y)
    return Point((x + (other.x - x) * (length / whole)).roundToInt(), (y + (other.y - y) * (length / whole)).roundToInt())
}

/** The ids of all shapes that [ids] are tied to, themselves among them. */
internal fun Board.tiedTo(ids: Set<Uuid>): Set<Uuid> {
    val found = ids.toHashSet()
    val constraints = all<Constraint>().map { held -> held.members.map { it.id } }
    do {
        val more = constraints.filter { members -> members.any { it in found } && members.any { it !in found } }
        more.forEach(found::addAll)
    } while (more.isNotEmpty())
    return found
}

/** Where the line through [guide] that [isLevel], or else is upright, crosses this side; null where it doesn't. */
private fun Segment.crossing(guide: Point, isLevel: Boolean): Point? {
    val (from, to) = if (isLevel) a.y to b.y else a.x to b.x
    val wanted = if (isLevel) guide.y else guide.x
    if (from == to || wanted !in minOf(from, to)..maxOf(from, to)) return null
    val share = (wanted - from).toDouble() / (to.toDouble() - from)
    fun across(one: Int, other: Int) = (one + (other.toDouble() - one) * share).roundToInt()
    return if (isLevel) Point(across(a.x, b.x), wanted) else Point(wanted, across(a.y, b.y))
}

/** [free], or brought level with or straight over [from] where [at] is within two degrees of it. */
internal fun lined(at: Point, free: Point, from: Point?): Caught {
    if (from == null || at == from) return Caught(free)
    val (wide, high) = abs(at.x - from.x) to abs(at.y - from.y)
    return when {
        high <= wide * NEARLY -> Caught(Point(free.x, from.y), guide = from)
        wide <= high * NEARLY -> Caught(Point(from.x, free.y), guide = from)
        else -> Caught(free)
    }
}

/** The slope of two degrees, up to which a line is meant to be level, as in dittoCAD. */
internal const val NEARLY = 0.035

/** The direction in which something goes on smoothly from the end of a line or an arc that [place] is on, or null where it is on none. */
internal fun Board.wayOutOf(place: Caught): Double? {
    val on = place.on?.takeIf { place.by == CaughtBy.END }?.let { handles[it.id] }?.let(items::find) as? BoardShape
    val figure = on?.figure?.takeIf { it is Figure.Segment || it is Figure.Arc } ?: return null
    val path = figure.path().let { if (it.first().distance(place.at) < it.last().distance(place.at)) it.reversed() else it }
    val last = path.last()
    val along = path[path.lastIndex - 1].angleTo(last)
    val arc = figure as? Figure.Arc ?: return along
    // Square to the radius, on the side away from the arc.
    val square = arc.center.angleTo(last) + PI / 2
    return if (cos(square - along) > 0) square else square + PI
}
