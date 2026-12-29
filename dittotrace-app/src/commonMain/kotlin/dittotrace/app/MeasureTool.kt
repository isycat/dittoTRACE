package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.snapping.BoardSnapping
import dittotrace.board.snapping.SnapQuery
import dittotrace.board.view.BoardView
import dittotrace.geometry.Point
import dittotrace.snapping.EvenGrid
import dittotrace.snapping.SnapRange
import kotlin.math.hypot

/** Measures how far two places on a board are apart. The first press starts, the second one keeps the line until the next. */
internal class MeasureTool {
    /** From where and to where it measures, or null before the first press. */
    var line: Pair<Point, Point>? by mutableStateOf(null)
        private set
    private var isKept = true

    /** What was measured last, in the units of the board. */
    val length: Double? get() = line?.let { (a, b) -> hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) }

    fun press(at: Point) {
        line = if (isKept) at to at else line?.copy(second = at)
        isKept = !isKept
    }

    fun move(to: Point) {
        if (!isKept) line = line?.copy(second = to)
    }

    /** Lets go of what was measured. Whether there was something. */
    fun drop(): Boolean = (line != null).also {
        line = null
        isKept = true
    }
}

/** Where a tool acts when the pointer is [at], where a pixel shows [pixel] of the board: on a pad, a track or a line that is near, or else on the [grid]. */
internal fun BoardView.placeNear(at: Point, pixel: Double, snaps: Snaps, grid: EvenGrid? = null): Point =
    BoardSnapping(this, targets = snaps.targets()).snap(SnapQuery(at, SnapRange.of(pixel), grid)).at
