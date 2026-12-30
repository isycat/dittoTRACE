package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Anchor
import dittotrace.board.Constraint.Kind
import dittotrace.board.Constraint.Member
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.geometry.RealPoint
import dittotrace.geometry.rounded
import dittotrace.geometry.toReal
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import kotlin.math.round

/** One curve that is offset. [out] is 1 where a line's left or the outside of something round is away from the middle of all, else -1. */
private class OffsetSide(val shape: BoardShape, val out: Int) {
    /** The curve so [far] off to its left or its outside, as an endless line or a whole circle; null where nothing is left of a circle. */
    fun moved(far: Double): OffsetTrack? = when (val figure = shape.figure) {
        is Figure.Segment -> (figure.start.toReal() to figure.end.toReal()).let { (a, b) ->
            val way = (b - a) / (b - a).length
            OffsetTrack.Straight(a + way.left * far, way)
        }
        else -> figure.middle?.let { OffsetTrack.Round(it.toReal(), figure.roundness + far) }?.takeIf { it.radius > 0 }
    }
}

/** The [board] with an offset, the [new] curves there, and the constraint that shows its [size]. */
internal class OffsetMade(val board: Board, val new: Set<Uuid>, val size: Uuid)

/**
 * The [curves] of the sketch [scene] drawn again beside themselves: a line along its line, something round about the same centre, and two
 * that meet at a corner meeting again where their copies cross. Each is held off its own curve, all by one size.
 */
internal class SketchOffset(private val scene: SketchScene, private val curves: List<BoardShape>) {
    /** The ids of the copies and of what holds them off, the same ones each time that it is made in another size. */
    private val copies = curves.associate { it.id to Uuid.random() }
    private val holds = curves.associate { it.id to Uuid.random() }

    /** The ends of the curves by the points where they are, of which two at one place are a corner. */
    private val ends = scene.points.map { point ->
        point.at to point.members.filter { it.id in copies && (it.anchor == Anchor.START || it.anchor == Anchor.END) }
    }.filter { it.second.isNotEmpty() }
    private val corners = ends.filter { (_, members) -> members.size == 2 && members[0].id != members[1].id }.map { it.second }
    private val sides = sides()

    /** A tenth of the size of what is copied, to the hundredth of a millimetre. */
    val startingDistance: Double
        get() {
            val points = curves.flatMap { scene.pointsOf(it.id) }.map { it.at }
            val extent = maxOf(points.maxOf { it.x } - points.minOf { it.x }, points.maxOf { it.y } - points.minOf { it.y })
            return maxOf(1.0, round(extent * SHARE / HUNDREDTH)) * HUNDREDTH
        }

    /** Whether [at] is on the outer side of the curve [id], away from the middle of all. */
    fun isOutside(id: Uuid, at: Point): Boolean {
        val side = sides.getValue(id)
        val left = when (val figure = side.shape.figure) {
            is Figure.Segment -> (at - figure.start).toReal().dot((figure.end - figure.start).toReal().left) >= 0
            else -> figure.middle?.let { it.distance(at) > figure.roundness } ?: true
        }
        return left == (side.out > 0)
    }

    /** Whether the copy that [tie] holds is on the outer side of its curve. */
    fun isOutside(tie: Constraint): Boolean {
        val copy = scene.shape(tie.members[0].id)?.figure
        return isOutside(tie.members[1].id, (copy as? Figure.Segment)?.start ?: copy?.path()?.firstOrNull() ?: return true)
    }

    /** The board with the copies so [far] off, out from the middle or in towards it, or null where that leaves something round no room. */
    fun made(far: Double, isOut: Boolean, sum: String? = null): OffsetMade? {
        val figures = figures(far, isOut) ?: return null
        val shapes = curves.map { curve ->
            val graphic = curve.graphic.copy(figure = figures.getValue(curve.id))
            curve.copy(id = copies.getValue(curve.id), graphic = graphic, isLocked = false).asConstruction(false)
        }
        val ties = curves.map { curve ->
            Constraint(holds.getValue(curve.id), Kind.OFFSET, listOf(Member(copies.getValue(curve.id)), Member(curve.id)), far).withSum(sum)
        }
        val joints = corners.map { corner ->
            Constraint(Uuid.random(), Kind.COINCIDENT, corner.map { Member(copies.getValue(it.id), it.anchor) })
        }
        val board = scene.board.edited {
            shapes.forEach { add(it) }
            joints.forEach { add(it) }
            ties.forEach { add(it) }
        }
        return OffsetMade(board, copies.values.toSet(), ties.first().id)
    }

    /** The copies so [far] off, by the curves that they copy. */
    fun figures(far: Double, isOut: Boolean): Map<Uuid, Figure>? {
        val tracks = sides.mapValues { (_, side) -> side.moved(far * side.out * if (isOut) 1 else -1) ?: return null }
        val places = HashMap<Member, Point>()
        for ((at, members) in ends) for (member in members) places[member] = tracks.getValue(member.id).beside(at.toReal()).rounded()
        for (corner in corners) {
            val (a, b) = corner.map(places::getValue)
            // Where they run smoothly on into each other, the ends are together already.
            val meeting = if (a.distance(b) <= TOGETHER) {
                a
            } else {
                corner.map { tracks.getValue(it.id) }.let { (one, other) -> one.meetings(other) }
                    .minByOrNull { (it - a.toReal()).length }?.rounded() ?: a
            }
            corner.forEach { places[it] = meeting }
        }
        return curves.associate { curve ->
            curve.id to curve.figure.copied(tracks.getValue(curve.id)) { places.getValue(Member(curve.id, it)) }
        }
    }

    private fun Figure.copied(track: OffsetTrack, end: (Anchor) -> Point): Figure = when (this) {
        is Figure.Segment -> Figure.Segment(end(Anchor.START), end(Anchor.END))
        is Figure.Circle -> Figure.Circle(center, track.beside(edge.toReal()).rounded())
        is Figure.Arc -> between(end(Anchor.START), end(Anchor.END))
        else -> this
    }

    /** This arc with other ends, which runs the same way round. */
    private fun Figure.Arc.between(start: Point, end: Point): Figure {
        val arc = if (isGrowing) Figure.Arc.about(center, start, end) else Figure.Arc.about(center, end, start)
        return Figure.Arc(start, arc.mid, end, center)
    }

    /** Which side of each curve is the outer one. Curves that go on from each other at corners have it on the same side, all the way along. */
    private fun sides(): Map<Uuid, OffsetSide> {
        val points = curves.flatMap { scene.pointsOf(it.id) }.map { it.at.toReal() }
        val middle = points.fold(RealPoint(0.0, 0.0)) { sum, point -> sum + point } / points.size.toDouble()
        val byId = curves.associateBy { it.id }
        val found = HashMap<Uuid, OffsetSide>()
        for (curve in curves) {
            if (curve.id in found) continue
            val ways = waysFrom(curve.id)
            val left = ways.entries.sumOf { (id, way) -> way * byId.getValue(id).figure.leftOf(middle) }
            val isLeft = left >= 0
            for ((id, way) in ways) {
                val figure = byId.getValue(id).figure
                val out = if (isLeft) way else -way
                found[id] = OffsetSide(byId.getValue(id), if (figure is Figure.Segment || figure.isOutsideLeft) out else -out)
            }
        }
        return found
    }

    /** Which way each curve of the chain with the curve [first] runs along that chain: on, which is 1, or back. */
    private fun waysFrom(first: Uuid): Map<Uuid, Int> {
        val ways = linkedMapOf(first to 1)
        val open = ArrayDeque(listOf(first))
        while (open.isNotEmpty()) {
            val id = open.removeFirst()
            for (corner in corners.filter { corner -> corner.any { it.id == id } }) {
                val (own, next) = corner.sortedByDescending { it.id == id }
                if (next.id in ways) continue
                ways[next.id] = if (next.anchor == own.anchor) -ways.getValue(id) else ways.getValue(id)
                open += next.id
            }
        }
        return ways
    }

    /** How much of this has [middle] on its right rather than on its left. */
    private fun Figure.leftOf(middle: RealPoint): Double =
        path().zipWithNext { a, b -> ((a + b).toReal() / 2.0 - middle).dot((b - a).toReal().left) }.sum()

    /** Whether the outside of something round is on the left as one goes along it. */
    private val Figure.isOutsideLeft: Boolean get() = middle?.let { leftOf(it.toReal()) >= 0 } ?: true

    private companion object {
        const val SHARE = 0.1
        const val HUNDREDTH = FlatEye.BOARD_UNITS / 100.0

        /** Up to so many nanometres apart, two ends are at one place. */
        const val TOGETHER = 10.0
    }
}

/** The offsets that share one size with [tie]: those whose copies are joined with its copy, on and on. It is among them. */
internal fun Board.offsetsWith(tie: Constraint): List<Constraint> {
    if (tie.kind != Kind.OFFSET) return listOf(tie)
    val ties = all<Constraint>()
    val offsets = ties.filter { it.kind == Kind.OFFSET }.associateBy { it.members[0].id }
    val joined = HashMap<Uuid, MutableList<Uuid>>()
    for (joint in ties) {
        val (a, b) = joint.members.takeIf { joint.kind == Kind.COINCIDENT && it.size == 2 } ?: continue
        if (a.id !in offsets || b.id !in offsets) continue
        joined.getOrPut(a.id, ::ArrayList) += b.id
        joined.getOrPut(b.id, ::ArrayList) += a.id
    }
    val found = linkedSetOf(tie.members[0].id)
    val open = ArrayDeque(found)
    while (open.isNotEmpty()) joined[open.removeFirst()].orEmpty().filterTo(open, found::add)
    return ties.filter { it.kind == Kind.OFFSET && it.members[0].id in found }
}

/** This board with the copies that the offsets [chain] hold drawn anew so [far] off, on the side where they are; as it is where there is no room. */
internal fun Board.withOffsetsAt(chain: List<Constraint>, far: Double): Board {
    val scene = SketchScene(this, chain.flatMapTo(LinkedHashSet()) { tie -> tie.members.map { it.id } })
    val offset = SketchOffset(scene, chain.mapNotNull { scene.shape(it.members[1].id) }.ifEmpty { return this })
    val figures = offset.figures(far, offset.isOutside(chain.first())) ?: return this
    return edited {
        for (tie in chain) {
            val copy = scene.shape(tie.members[0].id) ?: continue
            val figure = figures[tie.members[1].id] ?: continue
            this[handles.getValue(copy.id)] = copy.copy(graphic = copy.graphic.copy(figure = figure))
        }
    }
}

/** An offset being placed: made where the curve [from] was pressed [at], it follows the pointer until a press, or Enter on a distance. */
internal class OffsetPlacing(private val offset: SketchOffset, private val from: BoardShape, private val at: Point) {
    private var isFollowing = false
    private var isOut = true

    /** The board on which it is placed. */
    val made: OffsetMade? = offset.made(offset.startingDistance, isOut)

    /** Whether it goes to the pointer at [to], which is so once that was further than [reach] from the press. */
    fun follows(to: Point, reach: Double): Boolean {
        isFollowing = isFollowing || to.distance(at) > reach
        return isFollowing && far(to) > LEAST
    }

    private fun far(to: Point): Double = from.figure.along(to).distance(to)

    /** That with the distance and on the side of the pointer at [to], or null where there is no room. */
    fun to(to: Point): Board? {
        isOut = offset.isOutside(from.id, to)
        return offset.made(maxOf(1.0, round(far(to) / FINEST)) * FINEST, isOut)?.board
    }

    fun typed(typed: Typed): Board? = typed[0]?.takeIf { it > 0 }?.let { offset.made(it, isOut, typed.sum(0)) }?.board

    /** Where this figure, going on past its ends, is nearest to [to]. */
    private fun Figure.along(to: Point): Point = when (this) {
        is Figure.Segment -> (end - start).toReal().let { way ->
            (start.toReal() + way * ((to - start).toReal().dot(way) / way.squaredLength)).rounded()
        }
        else -> middle?.takeIf {
            it != to
        }?.let { (it.toReal() + (to - it).toReal().let { way -> way * (roundness / way.length) }).rounded() }
            ?: to
    }

    companion object {
        /** The finest step of a size, a tenth of a micrometre. */
        private const val FINEST = FlatEye.BOARD_UNITS / 10_000.0

        /** The pointer is on the curve itself where it is no further from it, in nanometres. */
        private const val LEAST = 1000.0
        const val NO_ROOM = "That offset was not made: that far, it leaves a circle or an arc no room. Offset to the other side, or by less"
    }
}
