package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Anchor
import dittotrace.board.Constraint.Kind
import dittotrace.board.Constraint.Member
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import dittotrace.solver.Way
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.round
import kotlin.math.roundToInt

/** The list of what can still move in the sketch with the shapes [ids] on [ground], and what holds that. */
internal class SketchDefining(private val ground: SketchGround, private val ids: () -> Set<Uuid>?) {
    /** Whether the list of what can still move in it, or of what conflicts, is open. */
    var isListed: Boolean by mutableStateOf(false)
        private set

    /** What the pointer is on in that list. */
    var listed: SketchPick? by mutableStateOf(null)

    fun list(isOpen: Boolean) {
        isListed = isOpen
        listed = null
    }

    /** Puts [ties] on it as they are. */
    fun hold(ties: List<Constraint>) {
        val board = ground.board ?: return
        if (ties.isNotEmpty()) ground.keep("Add constraint", board.holding(ties), emptySet())
    }

    /** Gives all that can still move the size that it has now, in one step. */
    fun define() {
        val (board, ids) = (ground.board ?: return) to (ids() ?: return)
        val defined = board.fullyDefined(ids)
        if (defined !== board) ground.keep("Fully define", defined, emptySet())
    }
}

/** How a point can go that can go in these ways, as dittoCAD says it: anywhere, along one axis, or along a line at an angle. */
internal fun motionWords(ways: List<Way>): String {
    val way = ways.singleOrNull() ?: return "moves anywhere"
    // Up is towards smaller numbers on a board.
    val turn = (atan2(-way.y, way.x) * HALF_TURN / PI).mod(HALF_TURN)
    val degrees = if (turn >= HALF_TURN - HALF_DEGREE) 0.0 else turn
    return when {
        degrees < HALF_DEGREE -> "slides left and right"
        abs(degrees - RIGHT_ANGLE) < HALF_DEGREE -> "slides up and down"
        else -> "slides along a line at ${degrees.roundToInt()}\u00b0"
    }
}

/** What holds [point] where it is now, from the origin, along each axis that it can go. */
internal fun SketchScene.holding(point: ScenePoint): List<Constraint> {
    val ways = point.ways
    if (ways.isEmpty()) return emptyList()
    val isAcross = ways.size > 1 || abs(ways.single().x) >= abs(ways.single().y)
    val isUp = ways.size > 1 || !isAcross

    // Each from the left to the right or from below upwards, as it is written beside the first of them.
    fun apart(kind: Kind, long: Int): Constraint {
        val ends = listOf(Member(Constraint.ORIGIN, Anchor.CENTER), point.members.first())
        return Constraint(Uuid.random(), kind, if (long >= 0) ends else ends.reversed(), written(abs(long.toDouble())))
    }
    return listOfNotNull(
        if (isAcross) apart(Kind.HORIZONTAL_DISTANCE, point.at.x - board.origin.x) else null,
        if (isUp) apart(Kind.VERTICAL_DISTANCE, board.origin.y - point.at.y) else null,
    )
}

/** What holds the radius of the circle or arc [id] as it is now. */
internal fun SketchScene.holdingRadius(id: Uuid): List<Constraint> = listOfNotNull(
    shape(id)?.takeIf { id in rounds }?.let {
        Constraint(Uuid.random(), Kind.FIXED_RADIUS, listOf(Member(id)), written(it.figure.roundness))
    },
)

/**
 * This board with the sketch of the shapes [ids] held as it is: one step after the other, each free point from the origin and then
 * each free radius, until nothing can move or a step takes no freedom away. That step is left out. This board itself where none does.
 */
internal fun Board.fullyDefined(ids: Set<Uuid>): Board {
    var scene = SketchScene(this, ids)
    var left = scene.freedom
    while (left > 0 && scene.conflicts.isEmpty()) {
        val ties = scene.points.firstOrNull { it.ways.isNotEmpty() }?.let(scene::holding)
            ?: scene.rounds.firstOrNull()?.let(scene::holdingRadius)
            ?: break
        val next = SketchScene(scene.board.holding(ties), ids)
        if (next.conflicts.isNotEmpty() || next.freedom >= left) break
        scene = next
        left = next.freedom
    }
    return scene.board
}

/** [long] as a size that is typed says it, with four places of a millimetre. */
private fun written(long: Double): Double = round(long / FlatEye.BOARD_UNITS * PLACES) / PLACES * FlatEye.BOARD_UNITS

private const val PLACES = 10_000.0
private const val HALF_TURN = 180.0
private const val RIGHT_ANGLE = 90.0
private const val HALF_DEGREE = 0.5
