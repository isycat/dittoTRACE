package dittotrace.app

import com.isycat.compose.ditto.SketchConstraintKind
import com.isycat.compose.ditto.SketchState
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Kind
import dittotrace.board.constraints.ConstraintDiagnoser
import dittotrace.board.constraints.ConstraintDiagnosis
import dittotrace.board.constraints.anchorPoints
import dittotrace.board.constraints.motions
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.solver.Way

/** A curve of an open sketch along [path]. */
internal class SceneCurve(val id: Uuid, val path: List<Point>, val state: SketchState, val isConstruction: Boolean)

/** A point of an open sketch, which all of [members] are, and the [ways] in which it can still go. */
internal class ScenePoint(val at: Point, val members: Set<Constraint.Member>, val ways: List<Way>)

/** The sign of the constraint [tie] at one of the things that it holds. */
internal class SceneMark(val tie: Constraint, val kind: SketchConstraintKind, val at: Point, val isConflict: Boolean)

/** What an open sketch shows: the shapes [ids] of [board], with all their points, constraints and sizes. */
internal class SketchScene(val board: Board, val ids: Set<Uuid>) {
    val shapes: List<BoardShape> = ids.mapNotNull { id -> board.handles[id]?.let(board.items::find) as? BoardShape }
    val ties: List<Constraint> = board.all<Constraint>().filter { tie -> tie.members.isNotEmpty() && tie.members.any { it.id in ids } }
    private val motions = board.motions(ids)

    /** The circles and arcs whose radius can still change. */
    val rounds: Set<Uuid> get() = motions.rounds

    /** In how many ways it can still move. */
    val freedom: Int get() = motions.freedom
    private val diagnosis = if (ties.isEmpty()) ConstraintDiagnosis() else ConstraintDiagnoser().diagnose(board)
    val conflicts: Set<Uuid> = diagnosis.conflicting.toSet()

    /** The constraints that say what the others say already. */
    val repeating: Set<Uuid> = diagnosis.redundant.toSet() - conflicts

    val points: List<ScenePoint> = shapes.flatMap { shape -> shape.anchorPoints().map { it.at to it.of(shape) } }
        .groupBy({ it.first }, { it.second })
        .map { (at, members) -> ScenePoint(at, members.toSet(), members.firstNotNullOfOrNull { motions.points[it] }.orEmpty()) }

    val curves: List<SceneCurve> = shapes.map { shape ->
        val state = when {
            ties.any { tie -> tie.id in conflicts && tie.members.any { it.id == shape.id } } -> SketchState.CONFLICT
            shape.id in motions.rounds || pointsOf(shape.id).any { it.ways.isNotEmpty() } -> SketchState.FREE
            else -> SketchState.DEFINED
        }
        SceneCurve(shape.id, shape.figure.path(), state, shape.isConstruction)
    }

    val marks: List<SceneMark> = ties.flatMap { tie ->
        val kind = signOf(tie) ?: return@flatMap emptyList()
        placesOf(tie).map { SceneMark(tie, kind, it, tie.id in conflicts) }
    }

    /** What its curves enclose. */
    val regions: List<SketchRegion> by lazy { regionsOf(shapes.filter { !it.isConstruction }) }

    /** The middle of all points, the origin among them, which sizes stand away from. */
    val middle: Point = (points.map { it.at } + board.origin).let { all ->
        Point((all.sumOf { it.x.toLong() } / all.size).toInt(), (all.sumOf { it.y.toLong() } / all.size).toInt())
    }

    fun pointsOf(id: Uuid): List<ScenePoint> = points.filter { point -> point.members.any { it.id == id } }

    fun shape(id: Uuid): BoardShape? = shapes.find { it.id == id }

    /** What the constraints [ties] are about. */
    fun heldBy(ties: Set<Uuid>): Set<Constraint.Member> = this.ties.filter { it.id in ties }.flatMapTo(HashSet()) { it.members }

    /** The sign of [tie]. Ends that are together are one point and have none, but the centre of something round is a point of its own. */
    fun signOf(tie: Constraint): SketchConstraintKind? {
        val isAtOrigin = tie.members.any { it.id == Constraint.ORIGIN }
        if (tie.kind == Kind.COINCIDENT && isAtOrigin) return SketchConstraintKind.COINCIDENT
        val centres = tie.members.count { it.anchor == Constraint.Anchor.CENTER }
        val isOnOrigin = tie.kind == Kind.FIXED_POSITION && placesOf(tie).all { it == board.origin }
        if (tie.kind != Kind.COINCIDENT && !isOnOrigin) return tie.kind.sign
        return when (centres) {
            0 -> null
            1 -> SketchConstraintKind.COINCIDENT
            else -> SketchConstraintKind.CONCENTRIC
        }
    }

    /** Whether [tie] is one of its own, and not what makes one point of several ends. */
    fun isTold(tie: Constraint): Boolean = tie.kind.hasLength || tie.kind.hasAngle || signOf(tie) != null

    /** Which constraints of those [among] are told: what makes one point of several ends is no constraint to whoever draws. */
    fun told(among: Set<Uuid>): List<Constraint> = ties.filter { it.id in among && isTold(it) }

    fun placeOf(member: Constraint.Member): Point? =
        if (member.id == Constraint.ORIGIN) board.origin else points.find { member in it.members }?.at

    /** Where the signs of [tie] stand: at a point, where two curves touch, or on each of the curves. */
    private fun placesOf(tie: Constraint): List<Point> = when (tie.kind) {
        Kind.POINT_ON_LINE, Kind.MIDPOINT, Kind.FIXED_POSITION, Kind.COINCIDENT -> tie.members.firstNotNullOfOrNull(
            ::placeOf,
        ).let(::listOfNotNull)
        Kind.SYMMETRIC -> tie.members.mapNotNull(::placeOf).take(2)
        Kind.CONCENTRIC -> tie.members.firstNotNullOfOrNull { shape(it.id)?.figure?.middle }.let(::listOfNotNull)
        Kind.TANGENT -> listOfNotNull(touch(tie.members))
        else -> tie.members.mapNotNull { shape(it.id)?.figure?.signPlace }
    }

    /** Where two curves touch: at the point that they share, or else where the one comes nearest to the other. */
    private fun touch(members: List<Constraint.Member>): Point? {
        val (a, b) = members.mapNotNull { shape(it.id) }.takeIf { it.size == 2 } ?: return null
        val shared = points.find { point -> point.members.any { it.id == a.id } && point.members.any { it.id == b.id } && !point.isMiddle }
        if (shared != null) return shared.at
        val round = (if (a.figure is Figure.Segment) b else a).figure
        val other = if (round === a.figure) b.figure else a.figure
        val near = (other.middle ?: round.middle?.let(other::nearest)) ?: return null
        return round.nearest(near)
    }
}

private val ScenePoint.isMiddle: Boolean get() = members.all { it.anchor == Constraint.Anchor.CENTER }

/** The point that drill and placement files count from, where the axes of a sketch cross. */
internal val Board.origin: Point get() = setup.origin

/** The centre of a circle or an arc. */
internal val Figure.middle: Point? get() = (this as? Figure.Circle)?.center ?: (this as? Figure.Arc)?.center

/** Where a sign for this curve stands: in the middle of a line, a quarter of the way round a circle or an arc. */
private val Figure.signPlace: Point?
    get() = if (this is Figure.Segment) start.halfwayTo(end) else path().let { it.getOrNull(it.size / QUARTER) }

/** The sign of a constraint; none for sizes, and none for ends that are together, as they are one point. */
private val Kind.sign: SketchConstraintKind?
    get() = when (this) {
        Kind.HORIZONTAL -> SketchConstraintKind.LEVEL
        Kind.VERTICAL -> SketchConstraintKind.UPRIGHT
        Kind.PARALLEL -> SketchConstraintKind.PARALLEL
        Kind.COLLINEAR -> SketchConstraintKind.IN_LINE
        Kind.SYMMETRIC -> SketchConstraintKind.MIRRORED
        Kind.PERPENDICULAR -> SketchConstraintKind.PERPENDICULAR
        Kind.EQUAL_LENGTH, Kind.EQUAL_RADIUS -> SketchConstraintKind.EQUAL
        Kind.TANGENT -> SketchConstraintKind.TOUCHING
        Kind.CONCENTRIC -> SketchConstraintKind.CONCENTRIC
        Kind.POINT_ON_LINE -> SketchConstraintKind.ON_CURVE
        Kind.MIDPOINT -> SketchConstraintKind.MIDDLE
        Kind.FIXED_POSITION -> SketchConstraintKind.FIXED
        Kind.COINCIDENT, Kind.FIXED_LENGTH, Kind.FIXED_RADIUS, Kind.ANGULAR_DIMENSION, Kind.ARC_ANGLE -> null
        Kind.HORIZONTAL_DISTANCE, Kind.VERTICAL_DISTANCE, Kind.OFFSET -> null
    }

private const val QUARTER = 4
