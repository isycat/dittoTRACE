package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Anchor
import dittotrace.board.Constraint.Kind
import dittotrace.board.constraints.AddConstraint
import dittotrace.board.constraints.anchorPoints
import dittotrace.board.constraints.on
import dittotrace.board.constraints.repeats
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import kotlin.math.abs
import kotlin.math.roundToInt

/** The new [shapes] that [kind] drew by [places], put on this board and tied to what those places are on. */
internal fun Board.withSketched(kind: SketchKind, shapes: List<BoardShape>, places: List<Caught>, typed: Typed): Board {
    val ties = SketchTies(kind, shapes, places, typed).all().filter { tie ->
        tie.members.all {
            it.id in handles ||
                shapes.any { new -> new.id == it.id }
        }
    }
    val drawn = edited {
        shapes.forEach { add(it) }
        ties.forEach { add(it) }
    }
    if (kind == SketchKind.LINE) {
        return typed[1]?.takeIf { it.mod(HALF_CIRCLE) != 0.0 }?.let { drawn.turned(shapes.single(), it, typed.sum(1)) }
            ?: drawn.levelled(shapes.single())
    }
    val rectangle = shapes.singleOrNull()?.takeIf { it.figure is Figure.Rectangle } ?: return drawn
    val held = setOfNotNull(
        ShapeTie.WIDTH.takeIf { 0 in typed },
        ShapeTie.HEIGHT.takeIf { 1 in typed },
        ShapeTie.MIDDLE.takeIf { kind == SketchKind.MIDDLE_RECTANGLE },
    )
    return drawn.withTies(rectangle, held)
}

/** This board with the new [line] held at [degrees] from a level construction line that begins with it, as dittoCAD holds a typed angle. */
private fun Board.turned(line: BoardShape, degrees: Double, sum: String?): Board {
    val figure = line.figure as Figure.Segment
    val end = Point((figure.start.x + figure.start.distance(figure.end)).roundToInt(), figure.start.y)
    val level = line.copy(id = Uuid.random(), graphic = line.graphic.copy(figure = Figure.Segment(figure.start, end))).asConstruction(true)
    val angle = Kind.ANGULAR_DIMENSION.on(listOf(level, line))
    return edited {
        add(level)
        add(Constraint(Uuid.random(), Kind.COINCIDENT, listOf(level, line).map { Constraint.Member(it.id, Anchor.START) }))
        add(Constraint(Uuid.random(), Kind.HORIZONTAL, listOf(Constraint.Member(level.id))))
        // What was typed, and not what the ends come to on their places.
        angle?.let { add(it.copy(value = abs((degrees + HALF_CIRCLE).mod(2 * HALF_CIRCLE) - HALF_CIRCLE)).withSum(sum)) }
    }
}

private const val HALF_CIRCLE = 180.0

/** This board with the new [line] held level or upright where it is nearly so, though its ends were caught, if what they are on allows it. */
private fun Board.levelled(line: BoardShape): Board {
    val figure = line.figure as Figure.Segment
    val (wide, high) = abs(figure.end.x - figure.start.x) to abs(figure.end.y - figure.start.y)
    val kind = if (high <= wide * NEARLY) {
        Kind.HORIZONTAL
    } else if (wide <= high * NEARLY) {
        Kind.VERTICAL
    } else {
        return this
    }
    if (wide == 0 || high == 0) return this
    return (AddConstraint(Constraint(Uuid.random(), kind, listOf(Constraint.Member(line.id)))).applyTo(this) as? Outcome.Done)?.design
        ?: this
}

private class SketchTies(
    private val kind: SketchKind,
    private val shapes: List<BoardShape>,
    private val places: List<Caught>,
    private val typed: Typed,
) {
    private val found = ArrayList<Constraint>()

    fun all(): List<Constraint> {
        when (kind) {
            SketchKind.LINE -> line()
            SketchKind.ARC -> arc()
            SketchKind.ARC_THROUGH -> round()
            SketchKind.TANGENT_ARC -> tangent()
            SketchKind.CIRCLE -> round()
            SketchKind.SLOT -> slot()
            SketchKind.RECTANGLE -> rectangle()
            SketchKind.MIDDLE_RECTANGLE -> joinEnds(shapes)
            SketchKind.AREA, SketchKind.DIMENSION -> Unit
            SketchKind.TRIM, SketchKind.FILLET, SketchKind.CHAMFER, SketchKind.OFFSET -> Unit
        }
        return found
    }

    private fun tie(kind: Kind, vararg members: Constraint.Member) = keep(Constraint(Uuid.random(), kind, members.toList()))

    /** Holds [members] at what was typed at [index], if anything was. */
    private fun size(index: Int, kind: Kind, vararg members: Constraint.Member) {
        typed[index]?.let { keep(Constraint(Uuid.random(), kind, members.toList(), it).withSum(typed.sum(index))) }
    }

    private fun keep(new: Constraint) {
        if (found.none(new::repeats)) found += new
    }

    private fun line() {
        val shape = shapes.single()
        joinEnds(shapes)
        val figure = shape.figure as Figure.Segment
        if (figure.start.y == figure.end.y) tie(Kind.HORIZONTAL, Constraint.Member(shape.id))
        if (1 !in typed && figure.start.x == figure.end.x) tie(Kind.VERTICAL, Constraint.Member(shape.id))
        size(0, Kind.FIXED_LENGTH, Constraint.Member(shape.id))
    }

    private fun round() {
        val shape = shapes.single()
        joinEnds(shapes)
        // A place on the round itself, which is no end of it.
        val on = places.last().on?.takeIf { places.last().by == CaughtBy.END || places.last().by == CaughtBy.CENTRE }
        if (on != null) tie(Kind.POINT_ON_LINE, on, Constraint.Member(shape.id))
        size(0, Kind.FIXED_RADIUS, Constraint.Member(shape.id))
    }

    private fun arc() {
        val shape = shapes.single()
        joinEnds(shapes)
        // A curve through three places has its centre a hair beside where it was put.
        val center = shape.anchorPoints().first { it.anchor == Anchor.CENTER }.of(shape)
        places.first().tieFor(center)?.let { (kind, on) -> tie(kind, center, on) }
        size(0, Kind.FIXED_RADIUS, Constraint.Member(shape.id))
    }

    private fun tangent() {
        val shape = shapes.single()
        joinEnds(shapes)
        places.first().on?.let { tie(Kind.TANGENT, Constraint.Member(it.id), Constraint.Member(shape.id)) }
    }

    /** Four lines that hold together, two of them level and two upright. */
    private fun rectangle() {
        joinEnds(shapes)
        fun end(side: Int, anchor: Anchor) = Constraint.Member(shapes[side].id, anchor)
        for (side in shapes.indices) {
            tie(Kind.COINCIDENT, end(side, Anchor.END), end((side + 1) % shapes.size, Anchor.START))
            tie(if (side % 2 == 0) Kind.HORIZONTAL else Kind.VERTICAL, Constraint.Member(shapes[side].id))
        }
        for (side in 0..1) {
            val shown = if (typed.size > 1) shapes.indexOf(outermost(side)) else side
            size(side, Kind.FIXED_LENGTH, end(shown, Anchor.START), end(shown, Anchor.END))
        }
    }

    /** The lower of a rectangle's level sides, or the right one of its upright sides: typed both, its sizes are theirs. */
    private fun outermost(side: Int): BoardShape = listOf(shapes[side], shapes[side + 2])
        .maxBy { shape -> (shape.figure as Figure.Segment).start.let { if (side == 0) it.y else it.x } }

    private fun slot() {
        val (left, right, near, far) = shapes.takeIf { it.size == PARTS_OF_SLOT } ?: return
        joinEnds(listOf(near, far))
        for ((side, end) in listOf(left to near, left to far, right to near, right to far)) {
            for (a in side.anchorPoints()) {
                for (b in end.anchorPoints()) if (a.at == b.at) tie(Kind.COINCIDENT, a.of(side), b.of(end))
            }
            tie(Kind.TANGENT, Constraint.Member(side.id), Constraint.Member(end.id))
        }
        tie(Kind.EQUAL_RADIUS, Constraint.Member(near.id), Constraint.Member(far.id))
        val line = left.figure as Figure.Segment
        if (line.start.y == line.end.y) tie(Kind.HORIZONTAL, Constraint.Member(left.id))
        if (line.start.x == line.end.x) tie(Kind.VERTICAL, Constraint.Member(left.id))
        size(LENGTH_OF_SLOT, Kind.FIXED_LENGTH, Constraint.Member(left.id))
        typed[0]?.let { keep(Constraint(Uuid.random(), Kind.FIXED_RADIUS, listOf(Constraint.Member(near.id)), it / 2)) }
    }

    /** Ties the ends, corners and middles of [shapes] to what the places are on that they lie at. */
    private fun joinEnds(shapes: List<BoardShape>) {
        for (shape in shapes) {
            for (own in shape.anchorPoints()) {
                val place = places.find { it.at == own.at } ?: continue
                // What is put on the origin is held there.
                if (place.by == CaughtBy.ORIGIN) tie(Kind.FIXED_POSITION, own.of(shape))
                place.tieFor(own.of(shape))?.let { (kind, on) -> tie(kind, own.of(shape), on) }
            }
        }
    }

    companion object {
        const val PARTS_OF_SLOT = 4
    }
}

/** How [own] stays where this place was caught, and on what, or null where nothing holds it there. */
internal fun Caught.tieFor(own: Constraint.Member): Pair<Kind, Constraint.Member>? = on?.takeIf { it.id != own.id }?.let { on ->
    when (by) {
        CaughtBy.END, CaughtBy.CENTRE -> Kind.COINCIDENT to on
        CaughtBy.MIDDLE -> Kind.MIDPOINT to on
        CaughtBy.EDGE -> Kind.POINT_ON_LINE to on
        CaughtBy.ORIGIN, CaughtBy.NOTHING -> null
    }
}

/** What ties say of themselves, in the words that dittoCAD's sketches have for them. */
internal val Kind.words: String
    get() = when (this) {
        Kind.COINCIDENT -> "Coincident"
        Kind.HORIZONTAL -> "Level"
        Kind.VERTICAL -> "Upright"
        Kind.PARALLEL -> "Parallel"
        Kind.PERPENDICULAR -> "Perpendicular"
        Kind.COLLINEAR -> "In line"
        Kind.SYMMETRIC -> "Mirrored about the line"
        Kind.EQUAL_LENGTH, Kind.EQUAL_RADIUS -> "Equal"
        Kind.POINT_ON_LINE -> "On the curve"
        Kind.MIDPOINT -> "Halfway along the line"
        Kind.FIXED_POSITION -> "Fixed"
        Kind.FIXED_LENGTH -> "Length"
        Kind.CONCENTRIC -> "Concentric"
        Kind.FIXED_RADIUS -> "Radius"
        Kind.ANGULAR_DIMENSION, Kind.ARC_ANGLE -> "Angle"
        Kind.TANGENT -> "Touching"
        Kind.HORIZONTAL_DISTANCE -> "Across"
        Kind.VERTICAL_DISTANCE -> "Up"
        Kind.OFFSET -> "Offset"
    }

/** Those of the constraints of this board that are about the shape [id]. */
internal fun Board.tiesAbout(id: Uuid): List<Constraint> = all<Constraint>().filter { tie -> tie.members.any { it.id == id } }
