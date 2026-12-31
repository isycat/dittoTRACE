package dittotrace.app

import dittotrace.board.BoardDrawing
import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.Drill
import dittotrace.board.Footprint
import dittotrace.board.FootprintField
import dittotrace.board.Pad
import dittotrace.board.PadShape
import dittotrace.board.PadStack
import dittotrace.drawing.Figure
import dittotrace.drawing.Graphic
import dittotrace.drawing.Stroke
import dittotrace.drawing.StyledText
import dittotrace.drawing.TextFormat
import dittotrace.footprint.libraries.NO_REFERENCE
import dittotrace.geometry.Angle
import dittotrace.geometry.Point
import dittotrace.geometry.arcThrough
import dittotrace.geometry.corners
import dittotrace.geometry.normalized180
import dittotrace.geometry.rotated
import dittotrace.model.Layer
import dittotrace.model.LayerSet
import dittotrace.model.LibraryId
import dittotrace.model.Uuid
import kotlin.math.abs
import kotlin.math.roundToInt

/** Makes what a tool puts into a footprint. */
internal object NewInFootprint {
    fun with(footprint: Footprint, things: List<BoardItem>): Footprint = footprint.copy(
        pads = footprint.pads + things.filterIsInstance<Pad>(),
        drawings = footprint.drawings + things.filterIsInstance<BoardDrawing>(),
    )

    /** A pad like the last one of [footprint], with the next number. */
    fun pad(footprint: Footprint, at: Point): Pad {
        val number = (footprint.pads.mapNotNull { it.number.toIntOrNull() }.maxOrNull() ?: 0) + 1
        val last = footprint.pads.lastOrNull { it.canHaveNumber }
        if (last != null) return last.copy(id = Uuid.random(), number = "$number", at = at, pinName = "", pinType = "")
        val shape = PadShape(PadShape.Kind.ROUNDED_RECTANGLE, Point(PAD, PAD))
        val layers = LayerSet.of(Layer.FRONT_COPPER) + Layer.FRONT_MASK + Layer.FRONT_PASTE
        return Pad(Uuid.random(), "$number", Pad.Kind.SURFACE, at, PadStack(shape), layers)
    }

    /** A hole without copper. */
    fun hole(at: Point): Pad = Pad(
        Uuid.random(),
        "",
        Pad.Kind.HOLE,
        at,
        PadStack(PadShape(size = Point(HOLE, HOLE)), Drill(Point(HOLE, HOLE))),
        LayerSet.ALL_COPPER + Layer.FRONT_MASK + Layer.BACK_MASK,
    )

    fun lines(corners: List<Point>): List<BoardShape> = corners.zipWithNext { from, to ->
        shape(Figure.Segment(from, to))
    }

    fun shape(figure: Figure) = BoardShape(Uuid.random(), Graphic(figure, Stroke(LINE)), Layer.FRONT_SILK)

    /** What [kind] draws by its [places]: a box between corners, a circle about the first, or an arc between two through the third. */
    fun figure(kind: FootprintPen, places: List<Point>): Figure? = when (kind) {
        FootprintPen.BOX -> Figure.Rectangle(places[0], places[1]).takeIf { it.box.width > 0 && it.box.height > 0 }
        FootprintPen.CIRCLE -> Figure.Circle(places[0], places[1])
        FootprintPen.ARC -> arc(places[0], places[1], places[2])
        else -> null
    }

    /** The arc between [start] and [end] through [through], or null where they are in line. */
    private fun arc(start: Point, end: Point, through: Point): Figure.Arc? {
        val center = arcThrough(start, through, end)?.center?.run { Point(x.roundToInt(), y.roundToInt()) } ?: return null
        // An arc goes the way that the angle grows, so that its ends may have to change places.
        return listOf(Figure.Arc.about(center, start, end), Figure.Arc.about(center, end, start)).minBy { arc ->
            abs((Angle.between(center, through) - Angle.between(center, arc.mid)).normalized180().degrees)
        }
    }

    /** A line along what [kind] draws by the [places] that it has so far, or null where that is one through them. */
    fun outline(kind: FootprintPen, places: List<Point>): List<Point>? {
        if (kind !in FootprintPen.DRAWN || places.size != kind.places) return null
        return when (val figure = figure(kind, places)) {
            is Figure.Rectangle -> figure.box.corners() + figure.box.corners().first()
            is Figure.Circle -> (0..STEPS).map { figure.edge.rotated(figure.center, Angle.FULL * (it.toDouble() / STEPS)) }
            is Figure.Arc -> (0..STEPS).map { figure.start.rotated(figure.center, -figure.sweep * (it.toDouble() / STEPS)) }
            else -> null
        }
    }

    fun text(at: Point): BoardText = text("Text", at, Layer.FRONT_SILK)

    private fun text(words: String, at: Point, layer: Layer) =
        BoardText(Uuid.random(), StyledText(words, TextFormat(Point(TEXT, TEXT), thickness = LINE)), at, layer)

    /** A footprint called [name] with nothing in it yet but its reference and value. */
    fun empty(name: String): Footprint = Footprint(
        Uuid.random(),
        LibraryId("", name),
        Layer.FRONT_COPPER,
        fields = listOf(
            FootprintField(FootprintField.REFERENCE, text(NO_REFERENCE, Point(0, -OFF), Layer.FRONT_SILK)),
            FootprintField(FootprintField.VALUE, text(name, Point(0, OFF), Layer.FRONT_FABRICATION)),
        ),
        mounting = Footprint.Mounting.SURFACE,
    )

    /** What [thing] is turned about where it is alone, or null where that is its middle. */
    fun anchorOf(thing: BoardItem): Point? = when (thing) {
        is Pad -> thing.at
        is BoardText -> thing.at
        else -> null
    }

    private const val PAD = 1_000_000
    private const val HOLE = 1_000_000
    private const val STEPS = 64
    private const val LINE = 120_000
    private const val TEXT = 1_000_000
    private const val OFF = 3_000_000
}
