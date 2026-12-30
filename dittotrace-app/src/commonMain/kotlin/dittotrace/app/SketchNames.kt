package dittotrace.app

import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Anchor
import dittotrace.board.Constraint.Kind
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye

/** What the things of [scene] are called, in dittoCAD's words. */
internal class SketchNames(val scene: SketchScene) {
    /** Those of its constraints that are told of. That ends are together is none, as they are one point. */
    val told: List<Constraint> = scene.ties.filter(scene::isTold)

    fun curve(shape: BoardShape): String {
        val figure = shape.figure
        val named = when (figure) {
            is Figure.Segment -> "Line " + length(figure.start.distance(figure.end))
            is Figure.Circle -> "Circle R " + length(figure.roundness)
            is Figure.Arc -> "Arc R " + length(figure.roundness)
            is Figure.Bezier -> "Curve"
            is Figure.Rectangle -> "Rectangle"
            is Figure.Ellipse -> "Ellipse"
            is Figure.Polygon -> "Polygon"
        }
        return if (shape.isConstruction) "Construction " + lower(named) else named
    }

    fun point(at: Point): String {
        val origin = scene.board.origin
        if (at == origin) return "Origin"
        val (across, up) = scene.fromOrigin(at)
        return "Point at ${lengthWords(across)}, ${lengthWords(up)} mm"
    }

    /** [tie] by its number among [told] and by what it holds, as "3. Line 20 mm level". */
    fun numbered(tie: Constraint): String = "${told.indexOf(tie) + 1}. ${constraint(tie)}"

    fun constraint(tie: Constraint): String {
        val first = member(tie.members[0])
        val second = tie.members.getOrNull(1)?.let { lower(member(it)) }.orEmpty()
        val value = tie.sum ?: tie.value?.let { if (tie.kind.hasLength) length(it) else angleWords(it) }.orEmpty()
        return when (tie.kind) {
            Kind.COINCIDENT, Kind.POINT_ON_LINE -> "$first on $second"
            Kind.HORIZONTAL -> "$first level"
            Kind.VERTICAL -> "$first upright"
            Kind.PARALLEL -> "$first parallel to $second"
            Kind.COLLINEAR -> "$first in line with $second"
            Kind.SYMMETRIC -> "$first mirrored to $second across ${lower(member(tie.members.last()))}"
            Kind.PERPENDICULAR -> "$first perpendicular to $second"
            Kind.EQUAL_LENGTH, Kind.EQUAL_RADIUS -> "$first equal to $second"
            Kind.MIDPOINT -> "$first halfway along $second"
            Kind.TANGENT -> "$first touching $second"
            Kind.CONCENTRIC -> "$first round the centre of $second"
            Kind.FIXED_POSITION -> "$first fixed"
            Kind.FIXED_LENGTH -> if (tie.members.size == 1) "Length $value of ${lower(first)}" else "$value from ${lower(first)} to $second"
            Kind.FIXED_RADIUS -> "Radius $value of ${lower(first)}"
            Kind.ANGULAR_DIMENSION -> "Angle $value from ${lower(first)} to $second"
            Kind.HORIZONTAL_DISTANCE -> "$value across from ${lower(first)} to $second"
            Kind.VERTICAL_DISTANCE -> "$value up from ${lower(first)} to $second"
            Kind.OFFSET -> "$first $value off $second"
            Kind.ARC_ANGLE -> "Angle $value of ${lower(first)}"
        }
    }

    /** What [tie] is about, without what it holds of that. */
    fun subject(tie: Constraint): String = tie.members.joinToString(transform = ::member)

    private fun member(member: Constraint.Member): String {
        if (member.id == Constraint.ORIGIN) return "Origin"
        val point = if (member.anchor == Anchor.WHOLE) null else scene.points.find { member in it.members }
        return point?.let { point(it.at) } ?: scene.shape(member.id)?.let(::curve) ?: "Something beside the sketch"
    }

    private fun length(units: Double) = lengthWords(units / FlatEye.BOARD_UNITS) + " mm"

    /** A name inside another reads in lower case. */
    private fun lower(name: String) = if (name == "Origin") "the origin" else name.replaceFirstChar(Char::lowercase)
}

/** How far across and up [at] is from where the axes cross, in millimetres. */
internal fun SketchScene.fromOrigin(at: Point): Pair<Double, Double> =
    (at.x - board.origin.x) / FlatEye.BOARD_UNITS to (board.origin.y - at.y) / FlatEye.BOARD_UNITS
