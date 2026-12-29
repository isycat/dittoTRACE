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
import dittotrace.board.constraints.canSetLengthOf
import dittotrace.board.constraints.ChangeDimension
import dittotrace.board.constraints.DimensionText
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import kotlin.math.abs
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

    fun refuse(why: String)
}

/** A number that shows while something is drawn, and can be typed: the [value] is in millimetres or degrees. It stands off [at], away from [clearOf]. */
internal data class SketchSize(val name: String, val value: Double, val at: Point, val clearOf: Point, val isAngle: Boolean = false)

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
    var typed: Typed by mutableStateOf(emptyMap())
        private set

    /** Counts what was pressed, so that the fields for the sizes begin anew. */
    var step: Int by mutableStateOf(0)
        private set

    /** What is pulled, while something is. */
    var pull: SketchPull? by mutableStateOf(null)
        private set

    /** The shapes that are other while something is pulled. */
    var pulled: Map<Int, BoardShape> by mutableStateOf(emptyMap())
        private set

    /** The dimension whose length is asked for. */
    var asked: Uuid? by mutableStateOf(null)
        private set

    private var pointer: Point? by mutableStateOf(null)
    private var kept: Typed = emptyMap()

    /** Where the last press was, before it was caught by anything. */
    private var pressed: Point? = null

    /** Where the lines that go on from each other began. */
    private var chain: Point? = null
    private var pulledTo: Caught? by mutableStateOf(null)

    private val catch: SketchCatch? by derivedStateOf {
        val moving = pull?.moving.orEmpty()
        (pull?.before ?: ground.board)?.let { board -> SketchCatch(board, moving, ground::isSeen) }
    }

    /** Where the next place is, by the pointer and what was typed. */
    val next: Caught? by derivedStateOf { if (kind == null) pulledTo else pointer?.let(::placed) }

    /** What is drawn so far, with the pointer as its last place. */
    val figures: List<Figure> by derivedStateOf {
        val kind = kind
        if (kind == null || places.isEmpty()) emptyList() else kind.figures((places + listOfNotNull(next)).map { it.at })
    }

    /** The line around an area as far as it goes. */
    val corners: List<Point> get() = if (kind == SketchKind.AREA) (places + listOfNotNull(next)).map { it.at } else emptyList()

    /** The sizes of what is drawn now, each to be typed. */
    val sizes: List<SketchSize> by derivedStateOf { sizesNow() }

    /** Whether something is begun. */
    val isBegun: Boolean get() = places.isNotEmpty()

    /** Whether Enter has something to finish. */
    val canFinish: Boolean get() = asked != null || kind == SketchKind.LINE && isBegun || kind == SketchKind.AREA && places.size >= LEAST_CORNERS

    fun take(kind: SketchKind?) {
        drop()
        this.kind = kind
        pointer = null
    }

    fun hover(at: Point) {
        pointer = at
    }

    /** Lets go of what is begun. Whether there was anything. */
    fun drop(): Boolean {
        val had = isBegun || pull != null || asked != null
        places = emptyList()
        pull = null
        pulled = emptyMap()
        pulledTo = null
        asked = null
        chain = null
        forget()
        return had
    }

    private fun forget() {
        typed = emptyMap()
        kept = emptyMap()
        step++
    }

    /** Lets the sizes that were typed follow the pointer again. */
    fun untype() {
        if (asked != null) asked = null
        typed = emptyMap()
        step++
    }

    /** Takes [value], in millimetres or degrees, for the size at [index]. */
    fun type(index: Int, value: Double) {
        val size = sizes.getOrNull(index) ?: return
        typed = typed + (index to if (size.isAngle) value else value * FlatEye.BOARD_UNITS)
    }

    /** Places the next one as it was typed. */
    fun apply() {
        next?.let(::put)
    }

    fun press(at: Point) {
        pointer = at
        // After an undo, what the next line goes on from may be gone.
        if (places.any { it.on != null && ground.board?.handles?.containsKey(it.on.id) == false }) drop()
        val isAgain = isBegun && pressed?.let { it.distance(at) <= AGAIN * ground.pixel } == true
        pressed = at
        val to = placed(at)
        if (isAgain) finish() else if (places.lastOrNull()?.at != to.at) put(to)
    }

    /** Ends lines that go on, or closes an area. */
    fun finish() {
        val corners = places.map { it.at }
        if (kind == SketchKind.AREA) {
            if (corners.size < LEAST_CORNERS) return
            drop()
            ground.take(corners)
        } else if (kind == SketchKind.LINE) {
            drop()
        }
    }

    private fun put(to: Caught) {
        val kind = kind ?: return
        asked = null
        if (kind == SketchKind.DIMENSION) return measure(to)
        if (kind == SketchKind.AREA && places.size >= LEAST_CORNERS && to.at == places.first().at) return finish()
        if (places.isEmpty()) chain = to.at
        places = places + to
        if (places.size < (kind.places ?: if (kind == SketchKind.LINE) 2 else Int.MAX_VALUE)) {
            // The first size of a slot is how long it is, which holds once it is drawn.
            val length = typed[0].takeIf { kind == SketchKind.SLOT }
            forget()
            length?.let { kept = mapOf(LENGTH_OF_SLOT to it) }
            return
        }
        draw(kind)
    }

    private fun draw(kind: SketchKind) {
        val board = ground.board ?: return
        val all = places
        val shapes = kind.figures(all.map { it.at }).map(ground::shapeOf)
        val isWhole = (kind != SketchKind.SLOT || shapes.size > 2) && (kind != SketchKind.ARC || shapes.all { it.figure is Figure.Arc })
        if (shapes.isEmpty() || !isWhole) {
            places = all.dropLast(1)
            return ground.refuse(if (kind == SketchKind.RECTANGLE) "A rectangle needs a width and a height" else "These places are too close together")
        }
        val sizes = if (kind == SketchKind.LINE || kind == SketchKind.SLOT) kept + typed.filterKeys { it == 0 } else typed
        val made = board.withSketched(kind, shapes, all, sizes)
        val from = chain
        places = emptyList()
        forget()
        val isLine = kind == SketchKind.LINE
        ground.keep(kind.step, made, if (isLine) emptySet() else shapes.mapTo(HashSet()) { it.id })
        // Lines go on until one ends on something.
        if (isLine && all.last().by != CaughtBy.END) {
            chain = from
            val on = Constraint.Member(shapes.single().id, Constraint.Anchor.END)
            places = listOf(Caught(all.last().at, CaughtBy.END, on))
        }
    }

    /** Where the place at [at] goes, by what is there, by the places before it and by what was typed. */
    private fun placed(at: Point): Caught {
        val from = places.lastOrNull()
        val free = caught(at, listOfNotNull(from?.at.takeIf { goesOn }, chain.takeIf { goesOn && places.isNotEmpty() }).distinct())
        if (from == null || typed.isEmpty()) return free
        return Caught(sized(from.at, free.at) ?: free.at, isFree = false)
    }

    /** Whether the next place is where a line from the last one ends. */
    private val goesOn: Boolean
        get() = kind == SketchKind.LINE || kind == SketchKind.AREA || (places.size == 1 && (kind == SketchKind.SLOT || kind == SketchKind.ARC))

    private fun caught(at: Point, lines: List<Point>): Caught {
        val reach = REACH * ground.pixel
        val corner = places.firstOrNull()?.at.takeIf { kind == SketchKind.AREA && places.size >= LEAST_CORNERS }
        if (corner != null && corner.distance(at) <= reach) return Caught(corner, CaughtBy.END)
        // The place before this one is no place to go to.
        val near = catch?.near(at, reach)?.takeIf { it.at != places.lastOrNull()?.at }
        if (near != null && near.by != CaughtBy.EDGE) return near
        val line = lined(at, ground.free(at), lines, reach / 2)
        if (near == null) return line
        return edgeAt(line, reach) ?: near
    }

    /** Where the edge under a line that is level or upright crosses it, so that it is both on the one and as the other. */
    private fun edgeAt(line: Caught, reach: Double): Caught? {
        val guide = line.guides.singleOrNull() ?: return null
        val (shape, _) = catch?.edge(line.at, reach) ?: return null
        val on = Constraint.Member(shape.id).takeIf { shape.figure is Figure.Segment }
        return shape.sides().firstNotNullOfOrNull { side ->
            val isLevel = guide.y == line.at.y
            val (from, to) = if (isLevel) side.a.y to side.b.y else side.a.x to side.b.x
            val wanted = if (isLevel) guide.y else guide.x
            if (from == to || wanted !in minOf(from, to)..maxOf(from, to)) return@firstNotNullOfOrNull null
            val share = (wanted - from).toDouble() / (to.toDouble() - from)
            val across = if (isLevel) side.a.x + (side.b.x - side.a.x) * share else side.a.y + (side.b.y - side.a.y) * share
            val at = if (isLevel) Point(across.roundToInt(), wanted) else Point(wanted, across.roundToInt())
            Caught(at, CaughtBy.EDGE, on, line.guides).takeIf { at.distance(line.at) <= 2 * reach }
        }
    }

    /** [aim], moved to where the sizes that were typed put it; null where they can't. */
    private fun sized(from: Point, aim: Point): Point? {
        val first = typed[0]
        return when (kind) {
            SketchKind.RECTANGLE -> corner(from, aim, 1.0)
            SketchKind.MIDDLE_RECTANGLE -> corner(from, aim, 2.0)
            SketchKind.CIRCLE -> first?.let { from.towards(aim, it / 2) }
            SketchKind.DIMENSION, null -> null
            else -> {
                val (start, end) = (places.first().at to from).takeIf { places.size == 2 && !goesOn } ?: return along(from, aim)
                if (kind == SketchKind.ARC) {
                    first?.let { throughAtRadius(start, end, aim, it) }
                } else {
                    first?.let { end.besides(start, end, if (offLine(start, end, aim) < 0) -it / 2 else it / 2) }
                }
            }
        }
    }

    private fun along(from: Point, aim: Point): Point =
        from.at(typed[1] ?: from.degreesTo(aim), typed[0] ?: from.distance(aim))

    private fun corner(from: Point, aim: Point, parts: Double): Point {
        fun way(index: Int, raw: Int) = typed[index]?.let { (if (raw < 0) -it else it) / parts }?.roundToInt() ?: raw
        return Point(from.x + way(0, aim.x - from.x), from.y + way(1, aim.y - from.y))
    }

    private fun sizesNow(): List<SketchSize> {
        val from = places.lastOrNull()?.at ?: return emptyList()
        val to = next?.at ?: return emptyList()
        fun length(name: String, length: Double, at: Point, clearOf: Point) = SketchSize(name, length / FlatEye.BOARD_UNITS, at, clearOf)
        return when (kind) {
            SketchKind.RECTANGLE, SketchKind.MIDDLE_RECTANGLE -> {
                val box = (figures.singleOrNull() as? Figure.Rectangle)?.box
                val (wide, high) = box?.let { it.width.toDouble() to it.height.toDouble() } ?: (0.0 to 0.0)
                val middle = box?.center ?: to
                listOf(
                    length("Width", wide, Point(middle.x, box?.top ?: to.y), middle),
                    length("Height", high, Point(box?.right ?: to.x, middle.y), middle),
                )
            }
            SketchKind.CIRCLE -> listOf(length("Diameter", 2 * from.distance(to), to, from))
            SketchKind.DIMENSION, null -> emptyList()
            else -> if (goesOn) {
                val angle = SketchSize("Angle", from.degreesTo(to), to, from, isAngle = true)
                listOf(length("Length", from.distance(to), from.halfwayTo(to), besideLine(from, to)), angle)
            } else if (kind == SketchKind.ARC) {
                listOf(length("Radius", (figures.singleOrNull() as? Figure.Arc)?.radius?.toDouble() ?: 0.0, to, places.first().at.halfwayTo(from)))
            } else {
                listOf(length("Width", 2 * abs(offLine(places.first().at, from, to)), to, places.first().at.halfwayTo(from)))
            }
        }
    }

    /** A place beside the middle of a line, on the side where the lines before it are, or else below it. */
    private fun besideLine(from: Point, to: Point): Point {
        val middle = from.halfwayTo(to)
        val one = middle.besides(from, to, FlatEye.BOARD_UNITS.toDouble())
        val side = chain?.let { offLine(from, to, it) } ?: 0.0
        return if (if (side == 0.0) one.y >= middle.y else side > 0) one else middle.besides(from, to, -FlatEye.BOARD_UNITS.toDouble())
    }

    // Dimensions.

    /** What a dimension that is put down is about: the two places, or a circle. */
    private var round: BoardShape? = null

    private fun measure(to: Caught) {
        val board = ground.board ?: return
        when (places.size) {
            0 -> {
                val shape = if (to.by == CaughtBy.EDGE || to.by == CaughtBy.MIDDLE) catch?.edge(to.at, ground.pixel)?.first else null
                val ends = shape?.sides().orEmpty().minByOrNull { it.nearestPoint(to.at).distance(to.at) }
                round = shape?.takeIf { it.figure is Figure.Circle || it.figure is Figure.Arc }
                places = when {
                    round != null -> listOf(to, to)
                    ends != null -> listOf(ends.a, ends.b).map { end -> catch?.near(end, 0.0) ?: Caught(end) }
                    else -> listOf(to)
                }
            }
            1 -> places = places + to
            else -> {
                val dimension = round?.let { SketchDimensions.ofRound(it, to.at) } ?: SketchDimensions.between(places[0].at, places[1].at, to.at)
                val ties = round?.let { SketchDimensions.tiesOfRound(dimension, it) } ?: SketchDimensions.ties(dimension, places)
                places = emptyList()
                round = null
                val made = board.edited {
                    add(dimension)
                    ties.forEach { add(it) }
                }
                ground.keep("Dimension", made, setOf(dimension.id))
                ask(dimension.id)
            }
        }
        step++
    }

    /** What the dimension that is put down looks like now. */
    val dimension: Dimension? by derivedStateOf {
        val to = next?.at
        if (kind != SketchKind.DIMENSION || places.size < 2 || to == null) {
            null
        } else {
            round?.let { SketchDimensions.ofRound(it, to) } ?: SketchDimensions.between(places[0].at, places[1].at, to)
        }
    }

    /** Asks for the length of the dimension [id], where what it measures can follow. Whether it can. */
    fun ask(id: Uuid): Boolean {
        val board = ground.board ?: return false
        val found = board.handles[id]?.let(board.items::find) as? Dimension
        asked = found?.takeIf { !it.isLocked && board.canSetLengthOf(it) }?.id
        step++
        return asked != null
    }

    /** The dimension whose length is asked for, as it is on the board. */
    val askedNow: Dimension? get() = asked?.let { id -> ground.board?.let { board -> board.handles[id]?.let(board.items::find) } as? Dimension }

    fun answer(length: Double) {
        val id = asked ?: return
        asked = null
        val board = ground.board ?: return
        val handle = board.handles[id] ?: return
        val made = ChangeDimension(handle, DimensionText.Length((length * FlatEye.BOARD_UNITS).roundToInt(), Uuid.random())).applyTo(board)
        when (made) {
            is Outcome.Refused -> ground.refuse("What it measures is held, so that it can't be that long")
            is Outcome.Done -> ground.keep("Change length", made.design, setOf(id))
        }
    }

    // Pulling.

    /** The handle at [at] of one of [shapes], the first that has one there. */
    fun handleAt(at: Point, shapes: List<BoardShape>): Pair<BoardShape, dittotrace.handles.Handle>? = shapes.firstNotNullOfOrNull { shape ->
        HandlePull.handlesOf(shape).minByOrNull { it.at.distance(at) }?.takeIf { it.at.distance(at) <= REACH * ground.pixel }?.let { shape to it }
    }

    /** Begins to pull a handle of one of [shapes] at [at], or else to move all things [whole] where they are tied shapes. Whether it did. */
    fun lift(at: Point, shapes: List<BoardShape>, whole: Set<Uuid>): Boolean {
        val board = ground.board ?: return false
        val (shape, handle) = handleAt(at, shapes.filter { !it.isLocked }) ?: (null to null)
        val new = if (shape != null && handle != null) HandlePull(board, shape, handle.id, handle.at) else ShapesPull.of(board, whole, at)
        if (new == null || new.moving.any { id -> board.handles[id]?.let(board.items::find)?.isLocked == true && new !is HandlePull }) return false
        asked = null
        pull = new
        return true
    }

    fun carry(to: Point) {
        val pull = pull ?: return
        val whole = pull is ShapesPull
        // A thing that goes as a whole keeps the place on the grid that it had.
        val aim = if (whole) Caught(pull.from + (ground.free(to) - ground.free(pull.from))) else caught(to, pull.fixed)
        pulledTo = aim.takeIf { !whole }
        pull.pull(aim)
        pulled = pull.changed
    }

    /** Lets go of what is pulled. */
    fun letGo() {
        val done = pull ?: return
        val isChanged = pulled.isNotEmpty()
        drop()
        if (isChanged) ground.keep(done.name, done.now, emptySet())
    }

    private companion object {
        const val LEAST_CORNERS = 3
        const val LENGTH_OF_SLOT = 2

        /** How many pixels off a place it is caught. */
        const val REACH = 9

        /** Up to how many pixels from the last press another one is a press on the same place. */
        const val AGAIN = 3
    }
}

/** What the step is called that draws this. */
private val SketchKind.step: String
    get() = when (this) {
        SketchKind.LINE -> "Line"
        SketchKind.ARC -> "Arc"
        SketchKind.RECTANGLE, SketchKind.MIDDLE_RECTANGLE -> "Rectangle"
        SketchKind.CIRCLE -> "Circle"
        SketchKind.SLOT -> "Slot"
        SketchKind.AREA -> "Area"
        SketchKind.DIMENSION -> "Dimension"
    }
