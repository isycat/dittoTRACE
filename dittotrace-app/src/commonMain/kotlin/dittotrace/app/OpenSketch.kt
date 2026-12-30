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
import dittotrace.board.edited
import dittotrace.board.editing.DeleteItems
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye

/** The drawing on a [ground] that is open as a sketch, as one is in dittoCAD: which shapes it is, and what of it is pointed at and picked. */
internal class OpenSketch(private val ground: SketchGround, private val puller: SketchPuller, private val trim: SketchTrimmer) {
    private var opened: Set<Uuid>? by mutableStateOf(null)

    /** The shapes of it, or null while none is open. */
    val ids: Set<Uuid>? by derivedStateOf {
        val board = trim.trial ?: ground.board
        opened?.filterTo(LinkedHashSet()) { board?.handles?.containsKey(it) == true }
    }

    /** What it shows, as far as something is pulled now. */
    val scene: SketchScene? by derivedStateOf {
        val board = puller.pull?.let { pull ->
            puller.pulled
            pull.now
        } ?: trim.trial ?: ground.board
        ids?.let { ids -> board?.let { SketchScene(it, ids) } }
    }

    /** What of it is picked. */
    val picks = SketchPicks(ground, { ids.orEmpty() }) { scene }
    val sizes: List<SceneSize> by derivedStateOf { scene?.sizes().orEmpty() }

    /** The constraint whose sign the pointer is on. */
    var pointedTie: Uuid? by mutableStateOf(null)

    /** The size whose field is open. */
    var asked: SizeKey? by mutableStateOf(null)

    /** Whether what is drawn into it are construction curves. */
    var isConstruction: Boolean by mutableStateOf(false)
        private set

    /** Whether the list of what can still move in it, or of what conflicts, is open. */
    var listsFreedom: Boolean by mutableStateOf(false)
        private set

    /** What the pointer is on in that list. */
    var listed: SketchPick? by mutableStateOf(null)

    fun listFreedom(isOpen: Boolean) {
        listsFreedom = isOpen
        listed = null
    }

    /** Puts [ties] on it as they are. */
    fun hold(ties: List<Constraint>) {
        val board = ground.board ?: return
        if (ties.isNotEmpty()) ground.keep("Add constraint", board.holding(ties), emptySet())
    }

    /** Gives all that can still move the size that it has now, in one step. */
    fun define() {
        val (board, ids) = (ground.board ?: return) to (ids ?: return)
        val defined = board.fullyDefined(ids)
        if (defined !== board) ground.keep("Fully define", defined, emptySet())
    }

    /** Puts constraints on it. */
    val holding = SketchHolding(ground, picks) { scene }

    fun open(shapes: Set<Uuid>) {
        if (opened != null && shapes.isEmpty()) return
        opened = shapes
        isConstruction = false
        letGo()
    }

    /** Takes the new [shapes] into it. */
    fun add(shapes: Set<Uuid>) {
        opened = opened.orEmpty() + shapes
    }

    fun close() {
        if (opened == null) return
        letGo()
        opened = null
    }

    /** Lets go of what is picked. Whether there was anything. */
    fun letGo(): Boolean {
        listFreedom(false)
        val had = holding.arming != null || asked != null || picks.all.isNotEmpty()
        holding.disarm()
        pointedTie = null
        asked = null
        if (had) picks.take(emptyList())
        return had
    }

    /** A press at [at] with nothing in the hand. The second of two picks all that is connected, and on nothing it finishes the sketch. */
    fun press(at: Point, how: Pressing) {
        if (holding.arming != null) return holding.press(at, SKETCH_REACH * ground.pixel)
        val one = under(at)
        asked = null
        when {
            !how.isDouble -> picks.pick(one, how.adds)
            one == null -> close()
            else -> picks.take(scene?.connected(one).orEmpty())
        }
    }

    /** Begins to pull what is at [at], or else a frame. Whether either began. */
    fun lift(at: Point): Boolean {
        val scene = scene.takeIf { holding.arming == null } ?: return false
        val one = under(at)
        if (one != null && one !is SketchPick.Region) return puller.grab(scene, one, at)
        picks.begin(at)
        return true
    }

    /** Takes out what is picked, and with a point the curves that it is of. */
    fun delete() {
        val board = ground.board ?: return
        val gone = picks.all.flatMap { pick ->
            when (pick) {
                is SketchPick.Curve -> listOf(pick.id)
                is SketchPick.Tie -> listOf(pick.id)
                is SketchPick.Region, SketchPick.Origin -> emptyList()
                is SketchPick.End -> scene?.pointOf(pick)?.members.orEmpty().map { it.id }
            }
        }
        if (gone.isEmpty()) return
        when (val made = DeleteItems(gone.mapNotNullTo(HashSet()) { board.handles[it] }).applyTo(board)) {
            is Outcome.Refused -> ground.refuse(made.reason)
            is Outcome.Done -> {
                picks.take(emptyList())
                ground.keep("Delete", made.design, emptySet())
            }
        }
    }

    /** Makes the curves that are picked construction curves, or back; with none, all that is drawn from now on. */
    fun toggleConstruction() {
        val curves = picks.all.filterIsInstance<SketchPick.Curve>().mapTo(LinkedHashSet()) { it.id }
        val board = ground.board ?: return
        if (curves.isEmpty()) isConstruction = !isConstruction else ground.keep("Construction", board.withConstruction(curves), curves)
    }

    /** Gives the size [key] the [value] in millimetres or degrees, which it then keeps, with the [sum] that it comes of. */
    fun answer(key: SizeKey, value: Double, sum: String? = null) {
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
        }.withSum(sum)
        val before = if (old == null) board else board.edited { remove(board.handles.getValue(old.id)) }
        ground.keep("Change size", before.holding(listOf(new)), emptySet())
    }

    /** What of it is at [at]: a point before a curve, and a region last. While a constraint waits, only what that takes. */
    fun under(at: Point): SketchPick? {
        val reach = SKETCH_REACH * ground.pixel
        return if (holding.arming == null) scene?.run { at(at, reach) ?: regionAt(at) } else holding.under(at, reach)
    }
}

/** Whether something can still go somewhere. */
internal val ScenePoint.state: SketchState get() = if (ways.isEmpty()) SketchState.DEFINED else SketchState.FREE

/** What the constraints [ids] are about. */
internal fun OpenSketch.heldBy(ids: Set<Uuid>): Set<Constraint.Member> =
    scene?.ties?.filter { it.id in ids }?.flatMapTo(HashSet()) { it.members }.orEmpty()
