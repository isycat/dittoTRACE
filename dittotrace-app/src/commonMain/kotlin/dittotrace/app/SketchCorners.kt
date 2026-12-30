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
import dittotrace.geometry.toReal
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** The end [anchor] of [line], which goes from [at] on to [far]. */
internal class CornerSide(val line: BoardShape, val anchor: Anchor, val at: Point, val far: Point) {
    val long: Double get() = at.distance(far)
    val way: RealPoint get() = (far - at).toReal() / long

    /** The place so [far off][off] the corner on the line. */
    fun at(off: Double): Point = (at.toReal() + way * off).rounded()

    /** The line with its end at the corner moved to [point]. */
    fun ending(point: Point): BoardShape {
        val figure = if (anchor == Anchor.START) Figure.Segment(point, far) else Figure.Segment(far, point)
        return line.copy(graphic = line.graphic.copy(figure = figure))
    }
}

/** A corner of the sketch [scene] where two lines meet at an angle, and only they. */
internal class SketchCorner(private val scene: SketchScene, private val first: CornerSide, private val second: CornerSide) {
    /** The ids of what is made here, the same ones each time that it is made in another size. */
    private val ids = List(MOST_MADE) { Uuid.random() }
    private var used = 0
    private val half: Double get() = acos(first.way.dot(second.way).coerceIn(-1.0, 1.0)) / 2
    private val reach: Double get() = minOf(first.long, second.long)
    val isBent: Boolean get() = half > STRAIGHT && half < PI / 2 - STRAIGHT

    /** The size that [kind] begins with, a quarter of the shorter line, so that it always fits. */
    fun startingSize(kind: SketchKind): Double {
        val back = reach / QUARTER
        return maxOf(1.0, round((if (kind == SketchKind.FILLET) back * tan(half) else back) / FINEST)) * FINEST
    }

    /** The board with what [kind] makes of this corner in this [size], or null where a line is too short for that. */
    fun made(kind: SketchKind, size: Double): CornerMade? {
        used = 0
        val back = if (kind == SketchKind.FILLET) size / tan(half) else size
        return if (back >= reach) {
            null
        } else if (kind == SketchKind.FILLET) {
            filleted(size)
        } else {
            chamfered(size)
        }
    }

    /**
     * The board with this corner rounded to [radius]: each line ends where the arc touches it, which is held touching both, at that
     * radius. What held the corner goes with it.
     */
    private fun filleted(radius: Double): CornerMade {
        val off = radius / tan(half)
        val centre = (first.at.toReal() + (first.way + second.way).let { it / it.length } * (radius / sin(half))).rounded()
        val (a, b) = first.at(off) to second.at(off)
        // The short way round the corner.
        val isForward = (a - centre).toReal().cross((b - centre).toReal()) > 0
        val figure = if (isForward) Figure.Arc.about(centre, a, b) else Figure.Arc.about(centre, b, a)
        val arc = curve(figure)
        val size = tie(Kind.FIXED_RADIUS, Member(arc.id), value = radius)
        val ties = listOf(
            tie(Kind.COINCIDENT, first.end, Member(arc.id, if (isForward) Anchor.START else Anchor.END)),
            tie(Kind.COINCIDENT, second.end, Member(arc.id, if (isForward) Anchor.END else Anchor.START)),
            tie(Kind.TANGENT, Member(first.line.id), Member(arc.id)),
            tie(Kind.TANGENT, Member(second.line.id), Member(arc.id)),
            size,
        )
        val gone = scene.board.all<Constraint>().filter { it.isAtCorner || lengthOf(it) != null }
        return made(a to b, listOf(arc), gone, ties, size)
    }

    /**
     * The board with this corner cut off [back] along each line. The corner stays as a point to which two construction legs run, held on
     * their lines and of one length, which is the size.
     */
    private fun chamfered(back: Double): CornerMade {
        val (a, b) = first.at(back) to second.at(back)
        val cut = curve(Figure.Segment(a, b))
        val (legA, legB) = listOf(a, b).map { curve(Figure.Segment(first.at, it)).asConstruction(true) }
        val corner = Member(legA.id, Anchor.START)
        val size = tie(Kind.FIXED_LENGTH, corner, Member(legA.id, Anchor.END), value = back)
        val (gone, ties) = ArrayList<Constraint>() to ArrayList<Constraint>()
        for (old in scene.board.all<Constraint>()) {
            val measured = lengthOf(old)
            val members = if (measured != null) {
                listOf(measured.other, corner)
            } else if (old.isAtCorner) {
                old.members.map { if (it == first.end || it == second.end) corner else it }.distinct()
            } else {
                continue
            }
            gone += old
            // What held the two lines together there holds nothing now.
            if (members.size == old.members.size || measured != null) ties += old.copy(id = Uuid.random(), members = members)
        }
        ties += listOf(
            tie(Kind.COINCIDENT, corner, Member(legB.id, Anchor.START)),
            tie(Kind.COINCIDENT, first.end, Member(cut.id, Anchor.START)),
            tie(Kind.COINCIDENT, second.end, Member(cut.id, Anchor.END)),
            tie(Kind.COINCIDENT, first.end, Member(legA.id, Anchor.END)),
            tie(Kind.COINCIDENT, second.end, Member(legB.id, Anchor.END)),
            tie(Kind.COLLINEAR, Member(first.line.id), Member(legA.id)),
            tie(Kind.COLLINEAR, Member(second.line.id), Member(legB.id)),
            tie(Kind.EQUAL_LENGTH, Member(legA.id), Member(legB.id)),
            size,
        )
        return made(a to b, listOf(cut, legA, legB), gone, ties, size)
    }

    private fun made(
        ends: Pair<Point, Point>,
        shapes: List<BoardShape>,
        gone: List<Constraint>,
        ties: List<Constraint>,
        size: Constraint,
    ): CornerMade {
        val handles = scene.board.handles
        val made = scene.board.edited {
            gone.forEach { remove(handles.getValue(it.id)) }
            this[handles.getValue(first.line.id)] = first.ending(ends.first)
            this[handles.getValue(second.line.id)] = second.ending(ends.second)
            shapes.forEach { add(it) }
            ties.forEach { add(it) }
        }
        return CornerMade(made, shapes.mapTo(LinkedHashSet()) { it.id }, size.id)
    }

    private val CornerSide.end: Member get() = Member(line.id, anchor)
    private val CornerSide.other: Member get() = Member(line.id, if (anchor == Anchor.START) Anchor.END else Anchor.START)
    private val Constraint.isAtCorner: Boolean get() = members.any { it == first.end || it == second.end }

    /** The side whose whole length [tie] holds, which is up to the corner. */
    private fun lengthOf(tie: Constraint): CornerSide? =
        listOf(first, second).find { tie.kind == Kind.FIXED_LENGTH && tie.members == listOf(Member(it.line.id)) }

    private fun curve(figure: Figure): BoardShape =
        first.line.asConstruction(false).let { it.copy(id = ids[used++], graphic = it.graphic.copy(figure = figure)) }

    private fun tie(kind: Kind, vararg members: Member, value: Double? = null) = Constraint(ids[used++], kind, members.toList(), value)

    private companion object {
        /** A corner that turns by less than this, in radians, or whose lines lie in one, has nothing to round. */
        const val STRAIGHT = 5e-7
        const val QUARTER = 4

        /** The three curves and nine constraints of a corner that is cut off. */
        const val MOST_MADE = 12

        /** The finest step that a size begins with, a tenth of a micrometre. */
        const val FINEST = FlatEye.BOARD_UNITS / 10_000.0
    }
}

/** The [board] with a corner rounded or cut, the [new] curves there, and the constraint that is its [size]. */
internal class CornerMade(val board: Board, val new: Set<Uuid>, val size: Uuid)

/** The corner of this sketch at up to [reach] from [at], or null where no two lines meet, or more than they. */
internal fun SketchScene.cornerAt(at: Point, reach: Double): SketchCorner? {
    val point = (at(at, reach) as? SketchPick.End)?.let(::pointOf) ?: return null
    val sides = point.members.mapNotNull { member ->
        val line = shape(member.id)
        val figure = line?.figure as? Figure.Segment ?: return null
        CornerSide(line, member.anchor, point.at, if (member.anchor == Anchor.START) figure.end else figure.start)
    }
    if (sides.size != 2 || sides[0].line.id == sides[1].line.id) return null
    return SketchCorner(this, sides[0], sides[1]).takeIf { it.isBent }
}

private fun RealPoint.rounded() = Point(x.roundToInt(), y.roundToInt())
