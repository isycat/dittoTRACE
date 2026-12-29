package dittotrace.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.app.sketch.SketchState
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Kind
import dittotrace.board.constraints.AddConstraint
import dittotrace.board.edited
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye

/** The drawing on a [ground] that is open as a sketch, as one is in dittoCAD: which shapes it is, and what of it is pointed at and picked. */
internal class OpenSketch(private val ground: SketchGround, private val puller: SketchPuller) {
    private var opened: Set<Uuid>? by mutableStateOf(null)

    /** The shapes of it, or null while none is open. */
    val ids: Set<Uuid>? by derivedStateOf {
        val board = ground.board
        opened?.filterTo(LinkedHashSet()) { board?.handles?.containsKey(it) == true }
    }

    /** What it shows, as far as something is pulled now. */
    val scene: SketchScene? by derivedStateOf {
        val board = puller.pull?.let { pull ->
            puller.pulled
            pull.now
        } ?: ground.board
        ids?.let { ids -> board?.let { SketchScene(it, ids) } }
    }
    val sizes: List<SceneSize> by derivedStateOf { scene?.sizes().orEmpty() }

    /** The constraint whose sign is picked. */
    var tie: Uuid? by mutableStateOf(null)

    /** The constraint whose sign the pointer is on. */
    var pointedTie: Uuid? by mutableStateOf(null)

    /** The size whose field is open. */
    var asked: SizeKey? by mutableStateOf(null)

    fun open(shapes: Set<Uuid>) {
        if (opened == null || shapes.isNotEmpty()) opened = shapes
        forget()
    }

    /** Takes the new [shapes] into it. */
    fun add(shapes: Set<Uuid>) {
        opened = opened.orEmpty() + shapes
    }

    fun close() {
        opened = null
        forget()
    }

    /** Lets go of what is picked but no curve. Whether there was anything. */
    fun forget(): Boolean {
        val had = tie != null || asked != null
        tie = null
        pointedTie = null
        asked = null
        return had
    }

    /** What the constraint [id] is about. */
    fun heldBy(id: Uuid?): Set<Constraint.Member> = scene?.ties?.find { it.id == id }?.members?.toSet().orEmpty()

    /** Gives the size [key] the [value] in millimetres or degrees, which it then keeps. */
    fun answer(key: SizeKey, value: Double) {
        asked = null
        val board = ground.board ?: return
        val old = board.all<Constraint>().find { it.id == key.tie }
        val shape = key.measured?.let { board.handles[it] }?.let(board.items::find) as? BoardShape
        val new = when {
            old != null -> old.copy(value = if (old.kind == Kind.ANGULAR_DIMENSION) value else value * FlatEye.BOARD_UNITS)
            shape != null -> {
                val kind = if (shape.figure.middle == null) Kind.FIXED_LENGTH else Kind.FIXED_RADIUS
                Constraint(Uuid.random(), kind, listOf(Constraint.Member(shape.id)), value * FlatEye.BOARD_UNITS)
            }
            else -> return
        }
        val before = if (old == null) board else board.edited { remove(board.handles.getValue(old.id)) }
        val made = before.changedJoined(new.members.mapTo(HashSet()) { it.id }, AddConstraint(new)::applyTo)
        if (made is Outcome.Done) ground.keep("Change size", made.design, emptySet()) else ground.refuse(NO_SUCH_SIZE)
    }

    /** What of it is at [at]: a point before a curve. */
    fun under(at: Point): Any? {
        val reach = SKETCH_REACH * ground.pixel
        val scene = scene ?: return null
        val point = scene.points.minByOrNull { it.at.distance(at) }?.takeIf { it.at.distance(at) <= reach }
        return point?.members ?: scene.shapes.mapNotNull { shape -> shape.figure.nearest(at)?.let { shape.id to it.distance(at) } }
            .minByOrNull { it.second }?.takeIf { it.second <= reach }?.first
    }

    private companion object {
        const val NO_SUCH_SIZE = "What holds it doesn't let it be that long"
    }
}

/** Whether something can still go somewhere. */
internal val ScenePoint.state: SketchState get() = if (ways.isEmpty()) SketchState.DEFINED else SketchState.FREE
