package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.geometry.Point
import dittotrace.model.Uuid

/** What is picked or pointed at in an open sketch. */
internal sealed interface SketchPick {
    /** The point that [member] is, with all that are the same one. */
    data class End(val member: Constraint.Member) : SketchPick

    data class Curve(val id: Uuid) : SketchPick

    data class Tie(val id: Uuid) : SketchPick

    /** The area named [name] that curves close in. */
    data class Region(val name: RegionName) : SketchPick

    /** The place where the axes cross. */
    data object Origin : SketchPick
}

/** The frame that is drawn over a sketch, [from] where it began [to] where it is. Drawn leftwards it [isCrossing]: it takes what it crosses too. */
internal class SketchFrame(val from: Point, val to: Point, isFromBack: Boolean) {
    val isCrossing: Boolean = if (isFromBack) to.x > from.x else to.x < from.x
    private val across = minOf(from.x, to.x)..maxOf(from.x, to.x)
    private val down = minOf(from.y, to.y)..maxOf(from.y, to.y)

    fun takes(point: Point): Boolean = point.x in across && point.y in down

    fun takes(path: List<Point>): Boolean = path.all(::takes) || (isCrossing && path.zipWithNext().any { (a, b) -> crosses(a, b) })

    /** Whether the line from [a] to [b] keeps some length once it is cut off at the sides of the frame. */
    private fun crosses(a: Point, b: Point): Boolean {
        var (low, high) = 0.0 to 1.0
        for ((p, q, limits) in listOf(Triple(a.x, b.x, across), Triple(a.y, b.y, down))) {
            if (p == q) {
                if (p !in limits) return false
                continue
            }
            val long = q.toDouble() - p
            val (one, other) = (limits.first - p) / long to (limits.last - p) / long
            low = maxOf(low, minOf(one, other))
            high = minOf(high, maxOf(one, other))
        }
        return low <= high
    }
}

/** What is picked of the sketch on [ground] that has the shapes [ids], which looks like [scene]. */
internal class SketchPicks(private val ground: SketchGround, private val ids: () -> Set<Uuid>, private val scene: () -> SketchScene?) {
    /** What is picked but curves, which are what is chosen on the board. */
    private var others: List<SketchPick> by mutableStateOf(emptyList())

    val all: List<SketchPick> get() = ids().let { own -> ground.chosen.filter { it in own }.map { SketchPick.Curve(it) } } + others

    /** The frame that is drawn to pick what is in it, or null while none is. */
    var frame: SketchFrame? by mutableStateOf(null)
        private set

    /** Picks [new] and nothing else. */
    fun take(new: List<SketchPick>) {
        others = new.filter { it !is SketchPick.Curve }
        ground.choose(new.filterIsInstance<SketchPick.Curve>().mapTo(LinkedHashSet()) { it.id })
    }

    /** Picks [one] alone, or with [adds] takes it into what is picked or out of it. Null picks nothing. */
    fun pick(one: SketchPick?, adds: Boolean) = when {
        !adds -> take(listOfNotNull(one))
        one != null -> take(if (one in all) all - one else all + one)
        else -> Unit
    }

    fun begin(at: Point) {
        frame = SketchFrame(at, at, ground.isFromBack)
    }

    fun stretch(to: Point) {
        frame = frame?.let { SketchFrame(it.from, to, ground.isFromBack) }
    }

    /** Ends the frame without picking. Whether there was one. */
    fun drop(): Boolean = (frame != null).also { frame = null }

    /** Ends the frame, and picks what it takes, with [adds] beside what is picked already. */
    fun end(adds: Boolean) {
        val inside = frame?.let { scene()?.within(it) }.orEmpty()
        frame = null
        take(if (adds) (all + inside).distinct() else inside)
    }
}

/** What of this sketch [frame] takes: curves first, then points. */
internal fun SketchScene.within(frame: SketchFrame): List<SketchPick> =
    curves.filter { frame.takes(it.path) }.map { SketchPick.Curve(it.id) } + points.filter { frame.takes(it.at) }.map { it.pick }

/** What of this sketch is up to [reach] from [at]: a point before a curve, as it is smaller. */
internal fun SketchScene.at(at: Point, reach: Double): SketchPick? {
    val origin = board.origin.distance(at)
    val point = points.minByOrNull { it.at.distance(at) }?.takeIf { it.at.distance(at) <= minOf(reach, origin) }
    if (point != null) return point.pick
    if (origin <= reach) return SketchPick.Origin
    return curveAt(at, reach)
}

/** What of this sketch can still move: its free points, and the curves that move with them. */
internal val SketchScene.free: List<SketchPick>
    get() = points.filter { it.ways.isNotEmpty() }.map { it.pick } + shapes.filter { canMove(it.id) }.map { SketchPick.Curve(it.id) }

internal fun SketchScene.regionAt(at: Point): SketchPick? = regions.find { it.holds(at) }?.let { SketchPick.Region(it.name) }

internal fun SketchScene.curveAt(at: Point, reach: Double): SketchPick? =
    shapes.mapNotNull { shape -> shape.figure.nearest(at)?.let { shape.id to it.distance(at) } }
        .minByOrNull { it.second }?.takeIf { it.second <= reach }?.let { SketchPick.Curve(it.first) }

/** All that shares points with [pick], on and on: the curves and their points. */
internal fun SketchScene.connected(pick: SketchPick): List<SketchPick> {
    val found = when (pick) {
        is SketchPick.End -> pointOf(pick)?.let { setOf(it) }.orEmpty()
        is SketchPick.Curve -> pointsOf(pick.id).toSet()
        is SketchPick.Tie, is SketchPick.Region, SketchPick.Origin -> return listOf(pick)
    }.toMutableSet()
    val curves = HashSet<Uuid>()
    var next: Collection<ScenePoint> = found.toList()
    while (next.isNotEmpty()) {
        val more = next.flatMap { point -> point.members.map { it.id } }.filter(curves::add)
        next = more.flatMap(::pointsOf).filter(found::add)
    }
    return shapes.filter { it.id in curves }.map { SketchPick.Curve(it.id) } + points.filter { it in found }.map { it.pick }
}

internal fun SketchScene.pointOf(pick: SketchPick.End): ScenePoint? = points.find { pick.member in it.members }

private val ScenePoint.pick: SketchPick get() = SketchPick.End(members.first())

/** What is pulled where [pick] is, held at [from]; null where nothing of it can move. */
internal fun SketchScene.pullOf(pick: SketchPick, from: Point): SketchPull? = when (pick) {
    is SketchPick.End -> pointOf(pick)?.takeIf { it.ways.isNotEmpty() }?.let(::pointPull)
    is SketchPick.Curve -> shape(pick.id)?.takeIf { shape -> !shape.isLocked && canMove(shape.id) }?.let { curvePull(it, from) }
    is SketchPick.Tie, is SketchPick.Region, SketchPick.Origin -> null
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
    return ShapesPull.of(joined, setOf(shape.id), from) ?: LoosePull(joined, shape, from)
}
