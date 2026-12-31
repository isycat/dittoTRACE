package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.BoardShape
import dittotrace.board.Dimension
import dittotrace.board.constraints.ChangeDimension
import dittotrace.board.constraints.DimensionText
import dittotrace.board.constraints.canSetLengthOf
import dittotrace.board.edited
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt

/** Puts dimensions on a [ground], and asks for their lengths, which what they measure then follows. */
internal class SketchMeasure(private val ground: SketchGround) {
    /** The dimension whose length is asked for. */
    var asked: Uuid? by mutableStateOf(null)
        private set

    /** The circle or arc that a dimension that is put down is about, rather than two places. */
    private var round: BoardShape? = null

    /** Takes [to] as a place of the dimension that has [places] already, by what there is to [catch]. The places that it has then. */
    fun press(places: List<Caught>, to: Caught, catch: SketchCatch?): List<Caught> = when (places.size) {
        0 -> {
            val shape = if (to.by == CaughtBy.EDGE || to.by == CaughtBy.MIDDLE) catch?.edge(to.at, ground.pixel)?.first else null
            val side = shape?.sides().orEmpty().minByOrNull { it.nearestPoint(to.at).distance(to.at) }
            round = shape?.takeIf { it.figure is Figure.Circle || it.figure is Figure.Arc }
            when {
                round != null -> listOf(to, to)
                side != null -> listOf(side.a, side.b).map { end -> catch?.near(end, 0.0) ?: Caught(end) }
                else -> listOf(to)
            }
        }
        1 -> places + to
        else -> {
            put(places, to)
            emptyList()
        }
    }

    private fun put(places: List<Caught>, to: Caught) {
        val dimension = dimension(places, to.at)
        val ties = round?.let { SketchDimensions.tiesOfRound(dimension, it) } ?: SketchDimensions.ties(dimension, places)
        round = null
        val made = ground.board?.edited {
            add(dimension)
            ties.forEach { add(it) }
        } ?: return
        ground.keep("Dimension", made, setOf(dimension.id))
        ask(dimension.id)
    }

    /** What the dimension of [places] looks like that is written at [to]. */
    fun dimension(places: List<Caught>, to: Point): Dimension =
        (round?.let { SketchDimensions.ofRound(it, to) } ?: SketchDimensions.between(places[0].at, places[1].at, to)).let { plain ->
            ground.defaults?.let(plain::styledAsNew) ?: plain
        }

    /** Asks for the length of the dimension [id], where what it measures can follow. Whether it can. */
    fun ask(id: Uuid): Boolean {
        val board = ground.board ?: return false
        val found = board.handles[id]?.let(board.items::find) as? Dimension
        asked = found?.takeIf { !it.isLocked && board.canSetLengthOf(it) }?.id
        return asked != null
    }

    /** The dimension whose length is asked for, as it is on the board. */
    val askedNow: Dimension? get() = asked?.let { id ->
        ground.board?.let { board -> board.handles[id]?.let(board.items::find) } as? Dimension
    }

    /** Gives what the dimension measures the [length] in millimetres. */
    fun answer(length: Double) {
        val id = asked ?: return
        asked = null
        val board = ground.board ?: return
        val handle = board.handles[id] ?: return
        val change = ChangeDimension(handle, DimensionText.Length((length * FlatEye.BOARD_UNITS).roundToInt(), Uuid.random()))
        val made = board.changedJoined(board.tiedTo(setOf(id)), change::applyTo)
        when (made) {
            is Outcome.Refused -> ground.refuse("What it measures is held, so that it can't be that long")
            is Outcome.Done -> ground.keep("Change length", made.design, setOf(id))
        }
    }

    /** Asks no more. Whether it did. */
    fun drop(): Boolean {
        val had = asked != null
        asked = null
        return had
    }
}
