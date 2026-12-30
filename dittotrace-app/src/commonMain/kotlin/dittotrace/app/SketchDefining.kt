package dittotrace.app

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
    fun from(kind: Kind, long: Int) =
        Constraint(Uuid.random(), kind, listOf(Member(Constraint.ORIGIN, Anchor.CENTER), point.members.first()), written(abs(long.toDouble())))
    return listOfNotNull(
        if (isAcross) from(Kind.HORIZONTAL_DISTANCE, point.at.x - board.origin.x) else null,
        if (isUp) from(Kind.VERTICAL_DISTANCE, point.at.y - board.origin.y) else null,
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
