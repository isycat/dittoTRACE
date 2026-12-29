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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** What the pointer comes to while something is drawn or pulled. */
internal enum class CaughtBy { END, MIDDLE, CENTRE, EDGE, NOTHING }

/** A place that something drawn goes to: [on] what of the board it lies, and what it is level or upright with. */
internal data class Caught(
    val at: Point,
    val by: CaughtBy = CaughtBy.NOTHING,
    val on: Constraint.Member? = null,
    /** The places that it is level with or straight over, to which a dashed line leads. */
    val guides: List<Point> = emptyList(),
    /** Whether it lies on the grid or something else that is no drawing. */
    val isFree: Boolean = by == CaughtBy.NOTHING,
)

/** Finds the ends, middles, centres and edges of the drawn shapes on [board], but for those [except] some, which are [seen]. */
internal class SketchCatch(private val board: Board, private val except: Set<Uuid> = emptySet(), seen: (BoardItem) -> Boolean) {
    private val shapes: List<BoardShape> = board.all<BoardShape>().filter { it.id !in except && seen(it) }
    private val places: List<Caught> = shapes.flatMap { shape -> shape.anchorPoints().map { it.caught(shape) } + shape.middles() }

    /** What is at most [reach] from [at]: places before edges, and of each the nearest. */
    fun near(at: Point, reach: Double): Caught? = place(at, reach) ?: edge(at, reach)?.second

    private fun place(at: Point, reach: Double): Caught? =
        places.minByOrNull { it.at.distance(at) }?.takeIf { it.at.distance(at) <= reach }

    /** The shape whose edge is nearest to [at], and where it is. */
    fun edge(at: Point, reach: Double): Pair<BoardShape, Caught>? = shapes.mapNotNull { shape ->
        shape.figure.nearest(at)?.takeIf { it.distance(at) <= reach }?.let { shape to Caught(it, CaughtBy.EDGE, shape.asEdge()) }
    }.minByOrNull { (_, caught) -> caught.at.distance(at) }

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
private fun Figure.nearest(at: Point): Point? = when (this) {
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

/** Brings [at] level with or straight over one of [places] where it is nearly so, up to [reach] off. */
internal fun lined(at: Point, free: Point, places: List<Point>, reach: Double): Caught {
    val level = places.filter { abs(it.y - at.y) <= maxOf(reach, abs(it.x - at.x) * NEARLY) && it.x != at.x }.minByOrNull { abs(it.y - at.y) }
    val upright = places.filter { abs(it.x - at.x) <= maxOf(reach, abs(it.y - at.y) * NEARLY) && it.y != at.y }.minByOrNull { abs(it.x - at.x) }
    // One place can't have it both ways: then it would lie on it.
    val both = level != null && upright != null && level != upright
    val isLevel = level != null && (both || upright == null || abs(level.y - at.y) <= abs(upright.x - at.x))
    val isUpright = upright != null && (both || !isLevel)
    val to = Point(if (isUpright) upright.x else free.x, if (isLevel) level.y else free.y)
    return Caught(to, guides = listOfNotNull(level.takeIf { isLevel }, upright.takeIf { isUpright }))
}

/** The slope of two degrees, up to which a line is meant to be level, as in dittoCAD. */
private const val NEARLY = 0.035
