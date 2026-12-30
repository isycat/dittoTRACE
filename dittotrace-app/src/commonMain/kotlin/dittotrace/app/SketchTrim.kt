package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Anchor
import dittotrace.board.Constraint.Kind
import dittotrace.board.Constraint.Member
import dittotrace.board.constraints.repeats
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A [place] along a curve, [at] which it is cut by another [curve] or at the point [end] of the sketch. */
internal class TrimCut(val place: Double, val at: Point, val curve: Uuid?, val end: SketchPick?)

/** What a trim takes of [shape]: from the cut [from] to the cut [to], or from and to its own ends; all of it where there is neither. */
internal class TrimPiece(val shape: BoardShape, private val run: TrimRun, val from: TrimCut?, val to: TrimCut?) {
    val path: List<Point>
        get() {
            if (from == null && to == null) return shape.figure.path()
            val (start, end) = (from?.place ?: 0.0) to (to?.place ?: run.long)
            val span = if (end >= start) end - start else end - start + run.long
            return (0..STEPS).map { run.pointAt(start + span * it / STEPS) }
        }

    /** What is left of the curve, each piece with the places along it that it goes from and to. */
    fun left(): List<TrimLeft> = when {
        run.isRound && from != null && to != null -> listOf(run.between(to, from, shape))
        else -> listOfNotNull(from?.let { run.between(null, it, shape) }, to?.let { run.between(it, null, shape) })
    }

    fun placeOf(point: Point): Double = run.placeOf(point)

    private companion object {
        const val STEPS = 48
    }
}

/** What is left of a trimmed curve as the new [shape], whose anchors [first] and [last] are at the cuts [from] and [to] or else at the curve's own ends. */
internal class TrimLeft(val shape: BoardShape, val from: TrimCut?, val to: TrimCut?, val first: Anchor, val last: Anchor) {
    fun holds(place: Double): Boolean = when {
        from == null -> to == null || place <= to.place
        to == null -> place >= from.place
        from.place <= to.place -> place in from.place..to.place
        else -> place >= from.place || place <= to.place
    }
}

/** A line, a circle or an arc as a trim measures it: a place along it in nanometres from where it starts, up to [long]. */
internal sealed interface TrimRun {
    val long: Double
    val isRound: Boolean get() = false

    fun placeOf(point: Point): Double

    fun pointAt(place: Double): Point

    /** Where it meets [other], if both went on as whole lines and circles. */
    fun meetings(other: TrimRun): List<Pair<Double, Double>>

    /** The figure from [start] to [end], and whether that runs the other way. */
    fun part(start: Point, end: Point, middle: Point): Pair<Figure, Boolean>

    fun between(from: TrimCut?, to: TrimCut?, shape: BoardShape): TrimLeft {
        val (start, end) = (from?.place ?: 0.0) to (to?.place ?: long)
        val span = if (end >= start) end - start else end - start + long
        val (figure, isBack) = part(from?.at ?: ends(shape).first, to?.at ?: ends(shape).second, pointAt(start + span / 2))
        val new = shape.copy(id = Uuid.random(), graphic = shape.graphic.copy(figure = figure))
        return if (isBack) TrimLeft(new, from, to, Anchor.END, Anchor.START) else TrimLeft(new, from, to, Anchor.START, Anchor.END)
    }

    /** The curve's own ends in its own order, which are kept to the nanometre. */
    private fun ends(shape: BoardShape): Pair<Point, Point> = when (val figure = shape.figure) {
        is Figure.Segment -> figure.start to figure.end
        is Figure.Arc -> if (figure.isGrowing) figure.start to figure.end else figure.end to figure.start
        else -> pointAt(0.0) to pointAt(long)
    }

    /** Whether [point] is on it and no more than a hair off. */
    fun has(point: Point): Boolean = placeOf(point).let { it in -NEAR..long + NEAR && pointAt(it).distance(point) <= NEAR }

    class Straight(private val a: Point, private val b: Point) : TrimRun {
        override val long = a.distance(b)
        val from = Spot(a.x.toDouble(), a.y.toDouble())
        val way = Spot((b.x - a.x) / long, (b.y - a.y) / long)

        override fun placeOf(point: Point) = (point.x - from.x) * way.x + (point.y - from.y) * way.y

        override fun pointAt(place: Double) = Point((from.x + way.x * place).roundToInt(), (from.y + way.y * place).roundToInt())

        override fun part(start: Point, end: Point, middle: Point) = Figure.Segment(start, end) to false

        override fun meetings(other: TrimRun): List<Pair<Double, Double>> = when (other) {
            is Turning -> other.meetings(this).map { (theirs, own) -> own to theirs }
            is Straight -> {
                val across = way.x * other.way.y - way.y * other.way.x
                val (x, y) = other.from.x - from.x to other.from.y - from.y
                if (abs(across) < ALIKE) {
                    emptyList()
                } else {
                    listOf((x * other.way.y - y * other.way.x) / across to (x * way.y - y * way.x) / across)
                }
            }
        }
    }

    /** About [centre] from the angle [start] on by [sweep], as x and y count, or all the way round. */
    class Turning(private val centre: Point, private val radius: Double, private val start: Double, private val sweep: Double) : TrimRun {
        override val long = radius * sweep
        override val isRound = sweep == FULL_TURN

        override fun placeOf(point: Point): Double {
            val turn = (centre.angleTo(point) - start).mod(FULL_TURN)
            // A hair before the start is no whole way round.
            return radius * if (!isRound && turn > (sweep + FULL_TURN) / 2) turn - FULL_TURN else turn
        }

        override fun pointAt(place: Double) = (start + place / radius).let { angle ->
            Point((centre.x + radius * cos(angle)).roundToInt(), (centre.y + radius * sin(angle)).roundToInt())
        }

        override fun part(start: Point, end: Point, middle: Point): Pair<Figure, Boolean> {
            val ways = listOf(Figure.Arc.about(centre, start, end) to false, Figure.Arc.about(centre, end, start) to true)
            return ways.minBy { (arc) -> arc.mid.distance(middle) }
        }

        override fun meetings(other: TrimRun): List<Pair<Double, Double>> = places(other).map { placeOf(it) to other.placeOf(it) }

        private fun places(other: TrimRun): List<Point> = when (other) {
            is Straight -> {
                val (x, y) = other.from.x - centre.x to other.from.y - centre.y
                val half = x * other.way.x + y * other.way.y
                val left = half * half - (x * x + y * y - radius * radius)
                if (left < 0) emptyList() else listOf(-half - sqrt(left), -half + sqrt(left)).distinct().map(other::pointAt)
            }
            is Turning -> {
                val far = centre.distance(other.centre)
                if (far == 0.0 || far > radius + other.radius || far < abs(radius - other.radius)) {
                    emptyList()
                } else {
                    val along = (far * far + radius * radius - other.radius * other.radius) / (2 * far)
                    val half = sqrt((radius * radius - along * along).coerceAtLeast(0.0))
                    val way = Spot((other.centre.x - centre.x) / far, (other.centre.y - centre.y) / far)
                    listOf(half, -half).distinct().map { off ->
                        Point(
                            (centre.x + way.x * along - way.y * off).roundToInt(),
                            (centre.y + way.y * along + way.x * off).roundToInt(),
                        )
                    }
                }
            }
        }
    }

    class Spot(val x: Double, val y: Double)

    companion object {
        /** Up to so many nanometres off, a point is on a curve, and a cut at its end is that end. */
        const val NEAR = 100.0

        /** Lines whose directions differ by less are parallel. */
        private const val ALIKE = 1e-9

        /** The runs along [figure]: one, or for a shape with corners one for each side. */
        fun of(figure: Figure): List<TrimRun> = when (figure) {
            is Figure.Segment -> listOf(Straight(figure.start, figure.end))
            is Figure.Circle -> listOf(Turning(figure.center, figure.radius.toDouble(), 0.0, FULL_TURN))
            is Figure.Arc -> {
                val (start, end) = if (figure.isGrowing) figure.start to figure.end else figure.end to figure.start
                val from = figure.center.angleTo(start)
                listOf(Turning(figure.center, figure.center.distance(start), from, (figure.center.angleTo(end) - from).mod(FULL_TURN)))
            }
            else -> figure.path().zipWithNext().filter { (a, b) -> a != b }.map { (a, b) -> Straight(a, b) }
        }
    }
}

/** Whether this arc goes from its start to its end as angles grow when x and y count. */
internal val Figure.Arc.isGrowing: Boolean
    get() = center.angleTo(start).let { from -> (center.angleTo(mid) - from).mod(FULL_TURN) <= (center.angleTo(end) - from).mod(FULL_TURN) }

/** The piece of the curve within [reach] of [at] that a trim there takes: up to where others cross it or a point lies on it. */
internal fun SketchScene.trimAt(at: Point, reach: Double): TrimPiece? {
    val shape = (curveAt(at, reach) as? SketchPick.Curve)?.let { shape(it.id) } ?: return null
    val run = TrimRun.of(shape.figure).singleOrNull() ?: return null
    val inside = if (run.isRound) 0.0..run.long else TrimRun.NEAR..run.long - TrimRun.NEAR
    val crossed = shapes.filter { it.id != shape.id }.flatMap { other ->
        TrimRun.of(other.figure).flatMap { them ->
            run.meetings(them).filter { (_, theirs) -> them.isRound || theirs in 0.0..them.long }
                .map { (own, _) -> TrimCut(own, run.pointAt(own), other.id, null) }
        }
    }
    val own = pointsOf(shape.id)
    val points = (points - own.toSet()).filter {
        run.has(it.at)
    }.map { TrimCut(run.placeOf(it.at), it.at, null, SketchPick.End(it.members.first())) }
    val origin = board.origin.takeIf { run.has(it) }?.let { TrimCut(run.placeOf(it), it, null, SketchPick.Origin) }
    // A point where another curve crosses is the one cut there.
    val held = points + listOfNotNull(origin)
    val cuts = (held + crossed.filter { cut -> held.none { it.at.distance(cut.at) <= TrimRun.NEAR } }).filter { it.place in inside }
    val place = run.placeOf(at)
    val before = cuts.filter { it.place < place }.maxByOrNull { it.place }
    val after = cuts.filter { it.place > place }.minByOrNull { it.place }
    return when {
        !run.isRound -> TrimPiece(shape, run, before, after)
        cuts.size < 2 -> TrimPiece(shape, run, null, null)
        else -> TrimPiece(shape, run, before ?: cuts.maxBy { it.place }, after ?: cuts.minBy { it.place })
    }
}

/**
 * The tool that takes pieces of the curves of the sketch [open] on [ground] away: the one that is pressed, or all that the pointer is
 * dragged over, as one step.
 */
internal class SketchTrimmer(private val ground: SketchGround, private val open: () -> OpenSketch) {
    private var last: Point? by mutableStateOf(null)
    private var hasMoved = false

    /** The board as it is trimmed while the pointer is dragged on, or null before anything is. */
    var trial: Board? by mutableStateOf(null)
        private set

    val isUnderWay: Boolean get() = last != null
    private val reach: Double get() = SKETCH_REACH * ground.pixel

    /** The piece that a press at [at] takes away. */
    fun at(at: Point): TrimPiece? = open().scene?.trimAt(at, reach)

    /** Takes the piece at [at] away. Whether there was one. */
    fun press(at: Point): Boolean {
        val scene = open().scene ?: return false
        val piece = scene.trimAt(at, reach)
        if (piece == null) {
            ground.refuse("Trim takes away the piece of the curve you click")
            return false
        }
        val (board, left) = scene.trimmed(piece)
        keep(board, left)
        return true
    }

    private fun keep(board: Board, left: Set<Uuid>) {
        open().add(left)
        ground.keep("Trim", board, emptySet())
    }

    fun begin(at: Point): Boolean {
        last = at
        hasMoved = false
        return true
    }

    /** Takes each piece away that is between the last place of the pointer and [to]. */
    fun sweep(to: Point) {
        val from = last ?: return
        val steps = maxOf(1, ceil(from.distance(to) / (reach / 2)).toInt())
        for (step in (if (hasMoved) 1 else 0)..steps) {
            val scene = open().scene ?: break
            val piece = scene.trimAt(from.towards(to, from.distance(to) * step / steps), reach) ?: continue
            val (board, left) = scene.trimmed(piece)
            open().add(left)
            trial = board
        }
        hasMoved = true
        last = to
    }

    /** Ends the drag and keeps what it trimmed. Whether that was anything. */
    fun letGo(): Boolean {
        val (from, board) = last to trial
        drop()
        if (!hasMoved && from != null) return press(from)
        if (board == null) ground.refuse("Nothing trimmed: drag across the curves to trim") else keep(board, emptySet())
        return board != null
    }

    /** Gives up what was dragged. Whether it was. */
    fun drop(): Boolean {
        val had = isUnderWay
        last = null
        trial = null
        return had
    }
}

/** The board of this sketch with [piece] taken away, and the curves that are left of the one it was of. */
internal fun SketchScene.trimmed(piece: TrimPiece): Pair<Board, Set<Uuid>> {
    val left = piece.left()
    val old = ties.filter { tie -> tie.members.any { it.id == piece.shape.id } }
    val new = TrimmedTies(this, piece, left).all(old).fold(emptyList<Constraint>()) { so, tie ->
        if (so.any(tie::repeats)) so else so + tie
    }
    val changed = board.edited {
        old.forEach { remove(board.handles.getValue(it.id)) }
        remove(board.handles.getValue(piece.shape.id))
        left.forEach { add(it.shape) }
        new.forEach { add(it) }
    }
    return changed to left.mapTo(LinkedHashSet()) { it.shape.id }
}

/** The constraints on a curve of [scene] that hold for what is [left] of it without [piece]. */
private class TrimmedTies(private val scene: SketchScene, private val piece: TrimPiece, private val left: List<TrimLeft>) {
    private val id = piece.shape.id
    private val isLine = piece.shape.figure is Figure.Segment

    fun all(old: List<Constraint>): List<Constraint> =
        old.flatMap(::kept).filter { tie -> tie.members.distinct().size == tie.members.size } + ends() + together()

    /** The new ends stay where they were cut. */
    private fun ends(): List<Constraint> = left.flatMap { part ->
        listOf(part.from to part.first, part.to to part.last).mapNotNull { (cut, anchor) ->
            val own = Member(part.shape.id, anchor)
            when (val end = cut?.end) {
                null -> cut?.curve?.let { tie(Kind.POINT_ON_LINE, own, Member(it)) }
                is SketchPick.End -> tie(Kind.COINCIDENT, own, end.member)
                else -> tie(Kind.FIXED_POSITION, own)
            }
        }
    }

    /** Two pieces of a line stay in line, and two of an arc about one centre. */
    private fun together(): List<Constraint> {
        val (a, b) = left.takeIf { it.size == 2 }?.map { it.shape.id } ?: return emptyList()
        return listOf(
            if (isLine) {
                tie(
                    Kind.COLLINEAR,
                    Member(a),
                    Member(b),
                )
            } else {
                tie(Kind.COINCIDENT, Member(a, Anchor.CENTER), Member(b, Anchor.CENTER))
            },
        )
    }

    private fun kept(old: Constraint): List<Constraint> {
        val whole = old.members.any { it.id == id && it.anchor == Anchor.WHOLE }
        if (whole && old.kind == Kind.FIXED_LENGTH) return if (old.members.size == 1) listOfNotNull(length(old)) else emptyList()
        // A point that is where the curve is cut is held there by that alone.
        val point = old.members.singleOrNull { it.anchor != Anchor.WHOLE }?.takeIf { it.id != id }?.let(::placeOf)
        val isCut = point != null && left.any { part -> listOfNotNull(part.from, part.to).any { it.at == point } }
        val parts: List<TrimLeft?> = if (!whole) {
            listOf(left.firstOrNull())
        } else {
            when (old.kind) {
                Kind.EQUAL_LENGTH, Kind.MIDPOINT, Kind.ARC_ANGLE -> emptyList()
                Kind.POINT_ON_LINE -> left.filter { point != null && !isCut && it.holds(piece.placeOf(point)) }.take(1)
                Kind.TANGENT -> touching(old)
                Kind.HORIZONTAL, Kind.VERTICAL, Kind.PARALLEL, Kind.PERPENDICULAR,
                Kind.COLLINEAR, Kind.CONCENTRIC, Kind.FIXED_RADIUS,
                -> left
                else -> left.take(1)
            }
        }
        return parts.mapNotNull { part ->
            val members = old.members.map { member -> if (member.id == id) moved(member, part) ?: return@mapNotNull null else member }
            old.copy(id = Uuid.random(), members = members)
        }
    }

    /** The piece that [old] touches where it is, where that is left. */
    private fun touching(old: Constraint): List<TrimLeft> {
        val other = old.members.find { it.id != id }?.id ?: return emptyList()
        val shared =
            scene.points.find { point ->
                point.members.any { it.id == other } &&
                    point.members.any { it.id == id && it.anchor != Anchor.CENTER }
            }
                ?: return left.take(1)
        return left.filter { it.holds(piece.placeOf(shared.at)) }.take(1)
    }

    /** The length of the whole line, which is how far its ends stay apart while both are there. */
    private fun length(old: Constraint): Constraint? {
        val (a, b) = listOf(Anchor.START, Anchor.END).map { moved(Member(id, it), null) ?: return null }
        return old.copy(id = Uuid.random(), members = listOf(a, b))
    }

    /** What [member] of the curve is now: of [part] where it is of all of it, or else the same end, or another that was the same point. */
    private fun moved(member: Member, part: TrimLeft?): Member? {
        val at = scene.points.find { member in it.members }
        return when (member.anchor) {
            Anchor.WHOLE, Anchor.CENTER -> (part ?: left.firstOrNull())?.let { Member(it.shape.id, member.anchor) }
            else -> left.firstNotNullOfOrNull { new -> new.own(member) } ?: at?.members?.firstOrNull { it.id != id }
        }
    }

    /** The anchor of this piece that is the end [member] of the curve, if it reaches there. */
    private fun TrimLeft.own(member: Member): Member? {
        val at = placeOf(member) ?: return null
        val figure = shape.figure
        val (start, end) = when (figure) {
            is Figure.Segment -> figure.start to figure.end
            is Figure.Arc -> figure.start to figure.end
            else -> return null
        }
        val anchor = listOf(first to from, last to to).find { (anchor, cut) ->
            cut == null &&
                (if (anchor == Anchor.START) start else end) == at
        }
        return anchor?.let { Member(shape.id, it.first) }
    }

    private fun placeOf(member: Member): Point? = scene.points.find { member in it.members }?.at

    private fun tie(kind: Kind, vararg members: Member) = Constraint(Uuid.random(), kind, members.toList())
}
