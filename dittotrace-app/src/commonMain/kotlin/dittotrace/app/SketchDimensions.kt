package dittotrace.app

import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Anchor
import dittotrace.board.Constraint.Kind
import dittotrace.board.Dimension
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import kotlin.math.roundToInt

/** Makes dimensions that stay on what they measure, so that this follows when their length is typed. */
internal object SketchDimensions {
    /** The distance between [start] and [end], written beside them where [beside] is. */
    fun between(start: Point, end: Point, beside: Point): Dimension = newDimension(start, end, offLine(start, end, beside).roundToInt())

    /** The radius of [shape], a circle or an arc, with its number towards [at]. */
    fun ofRound(shape: BoardShape, at: Point): Dimension? {
        val (center, radius) = when (val figure = shape.figure) {
            is Figure.Circle -> figure.center to figure.radius
            is Figure.Arc -> figure.center to figure.radius
            else -> return null
        }
        val rim = center.towards(at, radius.toDouble())
        val plain = newDimension(center, rim, 0)
        val leader = (center.distance(at) - radius).coerceAtLeast(LEAST_LEADER)
        return plain.copy(
            kind = Dimension.Radial(leader.roundToInt()),
            text = plain.text.copy(at = center.towards(at, radius + leader + LEAST_LEADER)),
            value = plain.value.copy(prefix = "R"),
        )
    }

    fun tiesOfRound(dimension: Dimension?, shape: BoardShape): List<Constraint> = dimension?.let {
        listOf(
            tie(Kind.COINCIDENT, Constraint.Member(it.id, Anchor.START), Constraint.Member(shape.id, Anchor.CENTER)),
            tie(Kind.POINT_ON_LINE, Constraint.Member(it.id, Anchor.END), Constraint.Member(shape.id)),
        )
    }.orEmpty()

    /** Ties the ends of [dimension] to what the two [places] are on. */
    fun ties(dimension: Dimension, places: List<Caught>): List<Constraint> =
        listOf(Anchor.START to places[0], Anchor.END to places[1]).mapNotNull { (anchor, place) ->
            val own = Constraint.Member(dimension.id, anchor)
            place.tieFor(own)?.let { (kind, on) -> tie(kind, own, on) }
        }

    private fun tie(kind: Kind, vararg members: Constraint.Member) = Constraint(Uuid.random(), kind, members.toList())

    private const val LEAST_LEADER = 1_000_000.0
}
