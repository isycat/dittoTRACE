package dittotrace.app

import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.geometry.Point
import dittotrace.model.Uuid

/** A point or a curve of what is drawn, as it is pointed at and pulled. */
internal sealed interface SketchPick {
    /** The point that [member] is, with all that are the same one. */
    data class End(val member: Constraint.Member) : SketchPick

    data class Curve(val id: Uuid) : SketchPick
}

/** What is up to [reach] from [at]: a point before a curve, as it is smaller. */
internal fun SketchScene.at(at: Point, reach: Double): SketchPick? =
    points.minByOrNull { it.at.distance(at) }?.takeIf { it.at.distance(at) <= reach }?.pick ?: curveAt(at, reach)

private fun SketchScene.curveAt(at: Point, reach: Double): SketchPick? =
    shapes.mapNotNull { shape -> shape.figure.nearest(at)?.let { shape.id to it.distance(at) } }
        .minByOrNull { it.second }?.takeIf { it.second <= reach }?.let { SketchPick.Curve(it.first) }

internal fun SketchScene.pointOf(pick: SketchPick.End): ScenePoint? = points.find { pick.member in it.members }

internal val ScenePoint.pick: SketchPick get() = SketchPick.End(members.first())

/** What is pulled where [pick] is, held at [from]; null where nothing of it can move. */
internal fun SketchScene.pullOf(pick: SketchPick, from: Point): SketchPull? = when (pick) {
    is SketchPick.End -> pointOf(pick)?.takeIf { it.ways.isNotEmpty() }?.let(::pointPull)
    is SketchPick.Curve -> shape(pick.id)?.takeIf { shape -> !shape.isLocked && canMove(shape.id) }?.let { curvePull(it, from) }
}

internal fun SketchScene.canMove(id: Uuid) = id in rounds || pointsOf(id).any { it.ways.isNotEmpty() }

private fun SketchScene.pointPull(point: ScenePoint): SketchPull? {
    val owners = point.members.mapNotNull { shape(it.id) }.distinctBy { it.id }
    if (owners.isEmpty() || owners.any { it.isLocked }) return null
    val shape = owners.first()
    val handle = HandlePull.placesOf(shape).minByOrNull { it.at.distance(point.at) } ?: return null
    val joined = board.withEndsHeld(setOf(shape.id)).first
    return HandlePull(joined, shape, handle.id, point.at, owners.mapTo(HashSet()) { it.id })
}

private fun SketchScene.curvePull(shape: BoardShape, from: Point): SketchPull? {
    val joined = board.withEndsHeld(setOf(shape.id)).first
    val round = HandlePull.roundOf(shape)?.takeIf { shape.id in rounds }
    if (round != null) return HandlePull(joined, shape, round.id, shape.figure.nearest(from) ?: from)
    return PlacesPull(joined, setOf(shape.id), emptySet(), from)
}
