package dittotrace.app

import com.isycat.compose.ditto.SketchConstraintKind
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Anchor
import dittotrace.board.Constraint.Kind
import dittotrace.board.Constraint.Member
import dittotrace.board.constraints.gapBetween
import dittotrace.board.constraints.on
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.geometry.toReal
import dittotrace.model.Uuid
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** What is picked in a sketch, as points, lines, and circles and arcs. */
internal class Picked(val scene: SketchScene, picks: List<SketchPick>) {
    val points: List<ScenePoint> = picks.mapNotNull { pick ->
        when (pick) {
            is SketchPick.End -> scene.pointOf(pick)
            SketchPick.Origin -> ScenePoint(scene.board.origin, setOf(Member(Constraint.ORIGIN, Anchor.CENTER)), emptyList())
            else -> null
        }
    }
    private val curves = picks.filterIsInstance<SketchPick.Curve>().mapNotNull { scene.shape(it.id) }
    val lines: List<BoardShape> = curves.filter { it.figure is Figure.Segment }
    val rounds: List<BoardShape> = curves.filter { it.figure.middle != null }
    val count: Int = picks.size
}

/** What a constraint needs picked, in any order: so many of each, [curves] being of either kind, and nothing else. */
internal class Need(private val points: Int = 0, private val lines: Int = 0, private val rounds: Int = 0, private val curves: Int = 0) {
    val size = points + lines + rounds + curves

    /** Whether all that is [picked] is of it. */
    fun holds(picked: Picked): Boolean {
        val more = maxOf(0, picked.lines.size - lines) + maxOf(0, picked.rounds.size - rounds)
        return picked.points.size + picked.lines.size + picked.rounds.size == picked.count && picked.points.size <= points && more <= curves
    }

    fun words(): String = listOf(points to "point", lines to "line", rounds to "circle or arc", curves to "curve").filter { it.first > 0 }
        .joinToString(" and ") { (count, what) -> if (count == 1) "a $what" else "two ${what.replace(" or ", "s or ")}s" }
}

/** The constraints that one can put on what is picked in a sketch: those of dittoCAD, each by its word there. */
internal enum class Hold(val title: String, val sign: SketchConstraintKind?, private vararg val needs: Need) {
    LEVEL("Level", SketchConstraintKind.LEVEL, Need(lines = 1)) {
        override fun of(picked: Picked) = whole(Kind.HORIZONTAL, picked.lines)
    },
    UPRIGHT("Upright", SketchConstraintKind.UPRIGHT, Need(lines = 1)) {
        override fun of(picked: Picked) = whole(Kind.VERTICAL, picked.lines)
    },
    PARALLEL("Parallel", SketchConstraintKind.PARALLEL, Need(lines = 2)) {
        override fun of(picked: Picked) = whole(Kind.PARALLEL, picked.lines)
    },
    IN_LINE("In line", SketchConstraintKind.IN_LINE, Need(lines = 2)) {
        override fun of(picked: Picked) = whole(Kind.COLLINEAR, picked.lines)
    },
    MIRRORED("Mirrored about the line", SketchConstraintKind.MIRRORED, Need(points = 2, lines = 1)) {
        override fun of(picked: Picked) = picked.lines.single().let { line ->
            val (a, b) = picked.points.map { it.besides(line.id) }
            if (a == null || b == null) emptyList() else listOf(tie(Kind.SYMMETRIC, a, b, Member(line.id)))
        }
    },
    PERPENDICULAR("Perpendicular", SketchConstraintKind.PERPENDICULAR, Need(lines = 2)) {
        override fun of(picked: Picked) = whole(Kind.PERPENDICULAR, picked.lines)
    },
    EQUAL("Equal", SketchConstraintKind.EQUAL, Need(lines = 2), Need(rounds = 2)) {
        override fun of(picked: Picked) =
            if (picked.lines.size == 2) whole(Kind.EQUAL_LENGTH, picked.lines) else whole(Kind.EQUAL_RADIUS, picked.rounds)
    },
    COINCIDENT("Coincident", SketchConstraintKind.COINCIDENT, Need(points = 2), Need(points = 1, curves = 1)) {
        override fun of(picked: Picked) =
            if (picked.points.size == 2) listOf(tie(Kind.COINCIDENT, picked.points[0].own, picked.points[1].own)) else ON_CURVE.of(picked)
    },
    TOUCHING(
        "Touching",
        SketchConstraintKind.TOUCHING,
        Need(lines = 1, rounds = 1),
        Need(rounds = 2),
        Need(points = 1, rounds = 1),
    ) {
        override fun of(picked: Picked): List<Constraint> = when {
            picked.rounds.size == 2 -> whole(Kind.TANGENT, picked.rounds)
            picked.lines.size == 1 -> touching(picked.lines[0], picked.rounds[0], picked.scene)
            else -> touchingAt(picked.points[0], picked.rounds[0], picked.scene)
        }
    },
    CONCENTRIC("Concentric", SketchConstraintKind.CONCENTRIC, Need(rounds = 2)) {
        override fun of(picked: Picked) = whole(Kind.CONCENTRIC, picked.rounds)
    },
    ON_CURVE("On the curve", SketchConstraintKind.ON_CURVE, Need(points = 1, curves = 1)) {
        override fun of(picked: Picked) = pointAnd(picked) { point, curve -> tie(Kind.POINT_ON_LINE, point, Member(curve)) }
    },
    MIDDLE("Halfway along the line", SketchConstraintKind.MIDDLE, Need(points = 1, lines = 1)) {
        override fun of(picked: Picked) = pointAnd(picked) { point, line -> tie(Kind.MIDPOINT, point, Member(line)) }
    },
    FIXED("Fixed", SketchConstraintKind.FIXED, Need(points = 1)) {
        // The origin stays without it.
        override fun of(picked: Picked) =
            picked.points.map { it.own }.filter { it.id != Constraint.ORIGIN }.map { tie(Kind.FIXED_POSITION, it) }
    },
    DIMENSION(
        "Dimension",
        null,
        Need(lines = 1),
        Need(rounds = 1),
        Need(points = 2),
        Need(points = 1, curves = 1),
        Need(curves = 2),
    ) {
        override fun of(picked: Picked): List<Constraint> {
            val (points, lines, rounds) = Triple(picked.points, picked.lines, picked.rounds)
            return when {
                picked.count == 1 && lines.size == 1 -> whole(Kind.FIXED_LENGTH, lines)
                picked.count == 1 -> whole(Kind.FIXED_RADIUS, rounds)
                points.size == 2 -> apart(picked.scene, points[0].own, points[1].own)
                points.size == 1 -> pointAnd(picked) { point, curve -> apart(picked.scene, point, Member(curve)).singleOrNull() }
                lines.size == 2 && !areNearlyParallel(lines[0], lines[1]) -> whole(Kind.ANGULAR_DIMENSION, lines)
                rounds.size == 2 && rounds[0].figure.middle != rounds[1].figure.middle ->
                    apart(picked.scene, Member(rounds[0].id, Anchor.CENTER), Member(rounds[1].id, Anchor.CENTER))
                else -> (lines + rounds).let { (a, b) -> apart(picked.scene, Member(a.id), Member(b.id)) }
            }
        }
    },
    ;

    /** The constraints on what is [picked], which one of [needs] fits. */
    protected abstract fun of(picked: Picked): List<Constraint>

    /** What this puts on what is [picked]; nothing where that is not what it needs. */
    fun on(picked: Picked): List<Constraint> = if (needs.any { it.holds(picked) && it.size == picked.count }) of(picked) else emptyList()

    fun wants(): String = needs.joinToString(", or ") { it.words() }

    /** Whether more can be picked beside what is [picked]. */
    fun wantsMore(picked: Picked): Boolean = needs.any { it.holds(picked) && it.size > picked.count }

    /** Whether what is [picked] is what it needs or a part of that. */
    fun accepts(picked: Picked): Boolean = wantsMore(picked) || on(picked).isNotEmpty()
}

private val ScenePoint.own: Member get() = members.first()

/** This point as one of anything but the curve [id], or null where it is a point of that. */
private fun ScenePoint.besides(id: Uuid): Member? = members.first().takeIf { members.none { it.id == id } }

private fun tie(kind: Kind, vararg members: Member, value: Double? = null) = Constraint(Uuid.random(), kind, members.toList(), value)

private fun whole(kind: Kind, shapes: List<BoardShape>): List<Constraint> = listOfNotNull(kind.on(shapes))

private fun pointAnd(picked: Picked, make: (Member, Uuid) -> Constraint?): List<Constraint> {
    val curve = (picked.lines + picked.rounds).single().id
    return listOfNotNull(picked.points.single().besides(curve)?.let { make(it, curve) })
}

/** [a] and [b] as far apart as they are now; nothing where they meet. */
private fun apart(scene: SketchScene, a: Member, b: Member): List<Constraint> {
    val gap = scene.board.gapBetween(a, b)?.let { (from, to) -> (to - from).length } ?: 0.0
    return if (gap < LEAST_GAP) emptyList() else listOf(tie(Kind.FIXED_LENGTH, a, b, value = gap))
}

/** [line] touching [round]: at its nearer end where it would touch past it. */
private fun touching(line: BoardShape, round: BoardShape, scene: SketchScene): List<Constraint> {
    val figure = line.figure as Figure.Segment
    val centre = checkNotNull(round.figure.middle).toReal()
    val way = (figure.end - figure.start).toReal()
    val along = (centre - figure.start.toReal()).dot(way) / way.squaredLength
    val end = figure.start.takeIf { along < 0 } ?: figure.end.takeIf { along > 1 }
    return whole(Kind.TANGENT, listOf(line, round)) + listOfNotNull(end?.let { onRound(it, line, round, scene) })
}

/** The one line that ends at [point] touching [round] there. */
private fun touchingAt(point: ScenePoint, round: BoardShape, scene: SketchScene): List<Constraint> {
    if (point.members.any { it.id == round.id }) return emptyList()
    val line = point.members.mapNotNull { scene.shape(it.id) }.filter { it.figure is Figure.Segment }.distinct().singleOrNull()
        ?: return emptyList()
    return whole(Kind.TANGENT, listOf(line, round)) + listOfNotNull(onRound(point.at, line, round, scene))
}

/** What holds the end of [line] at [at] on [round], or null where that is a point of it already. */
private fun onRound(at: Point, line: BoardShape, round: BoardShape, scene: SketchScene): Constraint? {
    val point = scene.pointsOf(line.id).find { it.at == at } ?: return null
    return point.besides(round.id)?.let { tie(Kind.POINT_ON_LINE, it, Member(round.id)) }
}

private fun areNearlyParallel(a: BoardShape, b: BoardShape): Boolean {
    val (u, v) = listOf(a, b).map { shape -> (shape.figure as Figure.Segment).let { (it.end - it.start).toReal() } }
    return abs(u.cross(v)) <= sin(PARALLEL * PI / HALF_CIRCLE) * u.length * v.length
}

/** Lines up to so many degrees from each other are as good as parallel. */
private const val PARALLEL = 2.0
private const val HALF_CIRCLE = 180.0

/** From so many nanometres on, things are apart. */
private const val LEAST_GAP = 2.0
