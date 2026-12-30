package dittotrace.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Dimension
import dittotrace.board.constraints.ChangeDimension
import dittotrace.board.constraints.DimensionText
import dittotrace.board.constraints.anchorPoints
import dittotrace.board.constraints.canSetLengthOf
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

/** What a [Sketcher] draws on: a board, or a footprint as if it were one. */
internal interface SketchGround {
    val board: Board?

    /** How much of the board a pixel shows. */
    val pixel: Double

    /** Whether something is seen, and can be caught. */
    fun isSeen(item: BoardItem): Boolean

    /** Where [at] goes when it comes to nothing drawn: to the grid or a pad. */
    fun free(at: Point): Point

    /** The new thing that [figure] is. */
    fun shapeOf(figure: Figure): BoardShape

    /** Takes [board] on as the step [name], and chooses the things [chosen] on it. */
    fun keep(name: String, board: Board, chosen: Set<Uuid>)

    /** Takes the corners around an area. */
    fun take(corners: List<Point>)

    /** What of the drawn shapes is chosen, in the order in which that was done. */
    val chosen: Set<Uuid>

    /** Chooses the things [ids] and nothing else. */
    fun choose(ids: Set<Uuid>)

    /** Whether it is seen from the back, where left and right are swapped. */
    val isFromBack: Boolean get() = false

    fun refuse(why: String)

    /** Says [why] no more, as it can be done now. */
    fun forgive(why: String) = Unit

    /** Puts the tool away, as what it drew is finished. */
    fun putAway()
}

/**
 * Draws on a [ground] as in a sketch of dittoCAD: places come to ends, middles, centres and edges, and stay on them; sizes show while
 * drawing and can be typed; what is drawn is pulled into shape by its ends, corners and sides.
 */
internal class Sketcher(private val ground: SketchGround) {
    /** What is drawn, or null while that is not the tool in the hand. */
    var kind: SketchKind? by mutableStateOf(null)
        private set

    /** The places that were pressed for what is drawn. */
    var places: List<Caught> by mutableStateOf(emptyList())
        private set

    /** The sizes that were typed for the place that is next, in nanometres or degrees. */
    var typed: Typed by mutableStateOf(Typed())
        private set

    /** Counts what was pressed, so that the fields for the sizes begin anew. */
    var step: Int by mutableStateOf(0)
        private set

    /** Pulls what is drawn already. */
    val puller = SketchPuller(ground)

    /** Takes pieces of curves away. */
    val trim = SketchTrimmer(ground) { open }

    /** What is open as a sketch, which takes in what is drawn. */
    val open: OpenSketch = OpenSketch(ground, puller, trim)

    /** Whether something is drawn or pulled just now. */
    val isBusy: Boolean get() = places.isNotEmpty() || puller.pull != null || open.picks.frame != null

    /** Puts dimensions down, and asks how long they are. */
    val measure = SketchMeasure(ground)

    /** Where the pointer is, or null before it is over the view. */
    var pointer: Point?
        get() = pointedAt
        set(to) {
            pointedAt = to
            to?.let { open.made.follow(it, SKETCH_REACH * ground.pixel) }
        }
    private var pointedAt: Point? by mutableStateOf(null)
    private var kept: Typed = Typed()

    /** Where the last press was, before it was caught by anything. */
    private var pressed: Point? = null

    private val catch: SketchCatch? by derivedStateOf {
        val pull = puller.pull
        val moving = pull?.own.orEmpty()
        puller.pulled
        (pull?.now ?: ground.board)?.let { board -> SketchCatch(board, moving, ground::isSeen) }
    }

    /** Where the next place is, by the pointer and what was typed. */
    val next: Caught? by derivedStateOf {
        when (kind) {
            null -> puller.to
            SketchKind.TRIM, SketchKind.FILLET, SketchKind.CHAMFER, SketchKind.OFFSET -> null
            else -> pointer?.let(::placed)
        }
    }

    /** What is drawn so far, with the pointer as its last place. */
    val figures: List<Figure> by derivedStateOf {
        val kind = kind
        if (kind == null || places.isEmpty()) emptyList() else figuresBy(kind, places + listOfNotNull(next))
    }

    /** The circle on which an arc about its centre will lie, while it is not known yet where that ends. */
    val ghost: Figure? get() = places.takeIf {
        kind == SketchKind.ARC && it.size == 2
    }?.let { (centre, start) -> Figure.Circle(centre.at, start.at) }

    private fun figuresBy(kind: SketchKind, places: List<Caught>) =
        kind.figures(places.map { it.at }, if (kind == SketchKind.TANGENT_ARC) ground.board?.wayOutOf(places.first()) ?: 0.0 else 0.0)

    /** The line around an area as far as it goes. */
    val corners: List<Point> get() = if (kind == SketchKind.AREA) (places + listOfNotNull(next)).map { it.at } else emptyList()

    /** The sizes of what is drawn now, each to be typed. */
    val sizes: List<DrawnSize> by derivedStateOf {
        if (open.made.tie != null) open.made.sizes(open.scene) else next?.let { stroke?.sizes(it.at, figures.singleOrNull()) }.orEmpty()
    }

    /** Whether something is begun. */
    val isBegun: Boolean get() = places.isNotEmpty()

    /** Whether Enter has something to finish. */
    val canFinish: Boolean get() = measure.asked != null || (kind == SketchKind.AREA && places.size >= LEAST_CORNERS)

    /** Takes the tool that draws [kind], or none. The end of the last line goes on as an arc, and that of an arc as a line. */
    fun take(kind: SketchKind?) {
        val end = places.lastOrNull()?.takeIf { kind != null && goesInto == kind }
        drop()
        open.holding.disarm()
        this.kind = kind
        if (kind != null && kind != SketchKind.AREA) open.open(emptySet())
        places = listOfNotNull(end)
        pointer = null
    }

    /** The other tool that goes on from what this one drew last, or null where there is nothing to go on from. */
    val goesInto: SketchKind?
        get() = (GOING_ON - kind).singleOrNull()?.takeIf { places.lastOrNull()?.let { ground.board?.wayOutOf(it) } != null }

    /** Lets go of what is begun. Whether there was anything. */
    fun drop(): Boolean {
        val hadPull = puller.drop()
        val hadFrame = open.picks.drop()
        val had = measure.drop() || hadPull || hadFrame || isBegun
        places = emptyList()
        if (isBending) kind = SketchKind.LINE
        isBending = false
        forget()
        return open.made.settle() || trim.drop() || had
    }

    private fun forget() {
        typed = Typed()
        kept = Typed()
        step++
    }

    /** Takes [value], in millimetres or degrees, for the size at [index], and keeps the [sum] that it comes of. */
    fun type(index: Int, value: Double, sum: String? = null) {
        val size = sizes.getOrNull(index) ?: return
        typed = typed.with(index, if (size.isAngle) value else value * FlatEye.BOARD_UNITS, sum)
    }

    /** Takes [values], in millimetres or degrees, for the sizes by their places, with the [sums] that they come of, and lets the others follow the pointer. */
    fun typeAll(values: Map<Int, Double>, sums: Map<Int, String> = emptyMap()) {
        typed = Typed()
        for ((index, value) in values) type(index, value, sums[index])
        if (open.made.tie != null) open.made.type(typed)
    }

    /** What of the open sketch the pointer is on, while nothing is pulled. */
    val pointed: SketchPick? by derivedStateOf {
        open.defining.listed
            ?: pointer?.takeIf { kind != SketchKind.AREA && kind != SketchKind.DIMENSION && !isDragging }?.let { open.under(it) }
    }

    /** The piece that a press with the tool that trims takes away. */
    val trimming: TrimPiece? by derivedStateOf {
        pointer?.takeIf { kind == SketchKind.TRIM && !isDragging }?.let(trim::at)
    }

    /** Places the next one as it was typed. */
    fun apply() {
        if (open.made.putDown()) return
        if (!open.made.settle()) next?.let(::put)
    }

    fun press(at: Point) {
        if (open.made.putDown()) return
        pointer = at
        if (kind?.isReshaping == true) return reshape(at)
        // After an undo, what the next line goes on from may be gone.
        if (places.any { it.on != null && ground.board?.handles?.containsKey(it.on.id) == false }) drop()
        val isAgain = kind == SketchKind.AREA && isBegun && pressed?.let { it.distance(at) <= AGAIN * ground.pixel } == true
        pressed = at
        val to = placed(at)
        if (isAgain) {
            finish()
        } else if (places.lastOrNull()?.at != to.at) {
            put(to)
        }
    }

    /** A press at [at] with a tool that changes what is there. */
    private fun reshape(at: Point) {
        if (kind == SketchKind.TRIM) return if (trim.press(at)) ground.putAway() else Unit
        if (kind == SketchKind.OFFSET) return open.copying.beginOffset(at)
        val tool = kind ?: return
        val isFillet = tool == SketchKind.FILLET
        val corner = open.scene?.cornerAt(at, SKETCH_REACH * ground.pixel)
            ?: return ground.refuse(
                if (isFillet) "A fillet rounds a corner where two lines meet" else "A chamfer cuts a corner where two lines meet",
            )
        val made = corner.made(tool, corner.startingSize(tool)) ?: return
        open.add(made.new)
        ground.keep(tool.step, made.board, emptySet())
        ground.putAway()
        open.made.wait(made.size) { corner.made(tool, it)?.board }
    }

    /** Closes an area. */
    fun finish() {
        val corners = places.map { it.at }
        if (kind != SketchKind.AREA || corners.size < LEAST_CORNERS) return
        drop()
        ground.take(corners)
    }

    private fun put(to: Caught) {
        val kind = kind ?: return
        measure.drop()
        when {
            kind == SketchKind.DIMENSION -> {
                places = measure.press(places, to, catch)
                step++
            }
            kind == SketchKind.TANGENT_ARC && places.isEmpty() && ground.board?.wayOutOf(to) == null ->
                ground.refuse("A tangent arc starts at the end of one line or arc")
            kind == SketchKind.AREA && places.size >= LEAST_CORNERS && to.at == places.first().at -> finish()
            else -> {
                places = places + to
                if (places.size < (kind.places ?: if (kind == SketchKind.LINE) 2 else Int.MAX_VALUE)) keepTyped(kind) else draw(kind)
            }
        }
    }

    /** How long a slot is and how large an arc is typed before it is drawn, and holds once it is. */
    private fun keepTyped(kind: SketchKind) {
        val first = if (kind == SketchKind.SLOT) {
            typed.only(0, LENGTH_OF_SLOT)
        } else if (kind == SketchKind.ARC) {
            typed.only(0)
        } else {
            Typed()
        }
        forget()
        kept = first
    }

    private fun draw(kind: SketchKind) {
        val board = ground.board ?: return
        val all = places
        val shapes = figuresBy(kind, all).map { ground.shapeOf(it).asConstruction(open.isConstruction) }
        val isWhole = (kind != SketchKind.SLOT || shapes.size > 2) && (!kind.isArc || shapes.all { it.figure is Figure.Arc })
        if (shapes.isEmpty() || !isWhole) {
            places = all.dropLast(1)
            return ground.refuse(kind.whyNot)
        }
        val sizes = kept.and(if (kind == SketchKind.TANGENT_ARC || kind == SketchKind.SLOT) typed.only(0) else typed)
        val made = board.withSketched(kind, shapes, all, sizes)
        places = emptyList()
        forget()
        // With them comes the level line that a typed angle is held from.
        open.add(made.all<BoardShape>().filter { it.id !in board.handles }.mapTo(HashSet()) { it.id })
        ground.keep(kind.step, made, emptySet())
        // Lines and tangent arcs go on until one ends on something that is drawn.
        if (kind in GOING_ON && all.last().by == CaughtBy.NOTHING) {
            // It may have been levelled.
            val shape = made.items[made.handles.getValue(shapes.single().id)] as BoardShape
            val end = shape.anchorPoints().filter { it.anchor != Constraint.Anchor.CENTER }.minBy { it.at.distance(all.last().at) }
            places = listOf(Caught(end.at, CaughtBy.END, end.of(shape)))
        }
        if (kind !in GOING_ON) ground.putAway()
    }

    /** What is drawn as far as its sizes go. */
    private val stroke: SketchStroke? get() = kind?.let { SketchStroke(it, places.map { place -> place.at }) }

    /** Where the place at [at] goes, by what is there, by the places before it and by what was typed. */
    private fun placed(at: Point): Caught {
        val from = places.lastOrNull()
        val free = caught(at, from?.at.takeIf { stroke?.isLevelled == true })
        if (from == null || typed.isEmpty) return free
        return Caught(stroke?.sized(free.at, typed) ?: free.at, isFree = false)
    }

    /** What is there at [at], or a place level with or straight over [line]. */
    private fun caught(at: Point, line: Point? = null): Caught {
        val reach = SKETCH_REACH * ground.pixel
        val corner = places.firstOrNull()?.at.takeIf { kind == SketchKind.AREA && places.size >= LEAST_CORNERS }
        if (corner != null && corner.distance(at) <= reach) return Caught(corner, CaughtBy.END)
        // The place before this one is no place to go to.
        val near = catch?.near(at, reach)?.takeIf { it.at != places.lastOrNull()?.at }
        if (near != null && near.by != CaughtBy.EDGE) return near
        val lined = lined(at, ground.free(at), line)
        return if (near == null) lined else catch?.edgeAt(lined, reach) ?: near
    }

    /** What the dimension that is put down looks like now. */
    val dimension: Dimension? by derivedStateOf {
        next?.takeIf { kind == SketchKind.DIMENSION && places.size >= 2 }?.let { measure.dimension(places, it.at) }
    }

    /**
     * Where a press goes on from the last line with an arc, if it is dragged: at the end of that line; or where it begins to trim all that
     * it is dragged over. Whether it does either.
     */
    fun bends(at: Point): Boolean {
        if (kind == SketchKind.TRIM) return trim.begin(at)
        val end =
            places.lastOrNull()?.takeIf { kind == SketchKind.LINE && it.at.distance(at) <= SKETCH_REACH * ground.pixel } ?: return false
        if (ground.board?.wayOutOf(end) == null) return false
        kind = SketchKind.TANGENT_ARC
        isBending = true
        pointer = at
        return true
    }

    /** Whether an arc is dragged from the end of a line. */
    var isBending: Boolean = false
        private set

    /** Ends the arc that is dragged at [at], and goes on with lines. */
    private fun bend(at: Point) {
        val from = places.lastOrNull()
        val to = placed(at)
        isBending = false
        // Let go where it was pressed, it was a press on the end of the line, which ends nothing.
        if (from != null && from.at.distance(to.at) > SKETCH_REACH * ground.pixel) put(to)
        kind = SketchKind.LINE
    }

    /** Whether something is dragged: a part of what is drawn, or an arc. */
    val isDragging: Boolean get() = trim.isUnderWay || puller.pull != null || open.picks.frame != null || isBending

    fun carry(to: Point) {
        when {
            trim.isUnderWay -> trim.sweep(to)
            isBending -> pointer = to
            open.picks.frame != null -> open.picks.stretch(to)
            else -> puller.carry(to) { caught(it) }
        }
    }

    /** Lets go of what is dragged. What a frame takes then [adds] to what is picked, or else takes its place. */
    fun letGo(adds: Boolean = false) {
        if (trim.isUnderWay) {
            if (trim.letGo()) ground.putAway()
        } else if (isBending) {
            pointer?.let(::bend)
        } else if (open.picks.frame != null) {
            open.picks.end(adds)
        } else if (puller.letGo()) {
            step++
        }
    }

    private companion object {
        const val LEAST_CORNERS = 3

        /** What goes on from its own end, until it ends on something. */
        val GOING_ON: Set<SketchKind?> = setOf(SketchKind.LINE, SketchKind.TANGENT_ARC)

        /** Up to how many pixels from the last press another one is a press on the same place. */
        const val AGAIN = 3
    }
}

/** Takes back an offset that is being placed, or else lets go of what is begun. Whether there was anything. */
internal fun Sketcher.stepBack(): Boolean = open.made.cancel() || drop()

/** How many pixels off a place it is caught. */
internal const val SKETCH_REACH = 8

/** Where the length of a slot is among what was typed, after its width, which is asked for last. */
internal const val LENGTH_OF_SLOT = 2

private val SketchKind.isArc: Boolean get() = this == SketchKind.ARC || this == SketchKind.ARC_THROUGH || this == SketchKind.TANGENT_ARC

/** Why nothing can be drawn by the places that were pressed. */
private val SketchKind.whyNot: String
    get() = when (this) {
        SketchKind.RECTANGLE, SketchKind.MIDDLE_RECTANGLE -> "A rectangle needs a width and a height"
        SketchKind.TANGENT_ARC -> "No arc reaches there: it lies straight on from where the arc starts"
        else -> "These places are too close together"
    }

/** What the step is called that draws this. */
private val SketchKind.step: String
    get() = when (this) {
        SketchKind.LINE -> "Line"
        SketchKind.ARC, SketchKind.ARC_THROUGH, SketchKind.TANGENT_ARC -> "Arc"
        SketchKind.RECTANGLE, SketchKind.MIDDLE_RECTANGLE -> "Rectangle"
        SketchKind.CIRCLE -> "Circle"
        SketchKind.SLOT -> "Slot"
        SketchKind.AREA -> "Area"
        SketchKind.DIMENSION -> "Dimension"
        SketchKind.TRIM -> "Trim"
        SketchKind.FILLET -> "Fillet"
        SketchKind.CHAMFER -> "Chamfer"
        SketchKind.OFFSET -> "Offset"
    }
