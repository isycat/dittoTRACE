package dittotrace.app

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dittotrace.board.Board
import dittotrace.board.Generator
import dittotrace.board.Track
import dittotrace.board.TrackArc
import dittotrace.board.TrackSegment
import dittotrace.board.generators.TuningPattern
import dittotrace.geometry.Point
import dittotrace.geometry.Segment
import dittotrace.painting.FlatEye
import dittotrace.routing.MeanderSettings
import dittotrace.routing.TuneMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A job that puts waves into tracks, whose frames can be pulled by their corners. */
internal interface WaveJob : BoardJob {
    /** What frames the waves of each net that got some, or that had some before it was pulled to where there is no room for them. */
    val frames: Map<Int, WaveFrame>

    /** How all the waves look. */
    var waves: MeanderSettings

    /** Where the waves of a net are to begin and to end, for those whose frames were pulled. */
    var places: Map<Int, Segment>
}

/**
 * The frame around waves, along the straight [line] that the track is without them: from so far [along] it to so far, in nanometres, and
 * from so far [across] it to so far, to the left of it first. The waves go [reach] further out than they are high.
 */
internal data class WaveFrame(
    val line: Segment,
    val along: ClosedFloatingPointRange<Double>,
    val across: ClosedFloatingPointRange<Double>,
    val reach: Double,
) {
    private val length = hypot((line.b.x - line.a.x).toDouble(), (line.b.y - line.a.y).toDouble())
    private val right = (line.b.x - line.a.x) / length
    private val down = (line.b.y - line.a.y) / length

    /** The place so [far] along the line and so far [out] from it. */
    fun place(far: Double, out: Double): Point =
        Point((line.a.x + far * right - out * down).roundToInt(), (line.a.y + far * down + out * right).roundToInt())

    /** How far along the line [p] is. */
    fun farOf(p: Point): Double = (p.x - line.a.x) * right + (p.y - line.a.y) * down

    /** How far from the line [p] is, less than nothing at its left. */
    fun outOf(p: Point): Double = (p.y - line.a.y) * right - (p.x - line.a.x) * down

    /** The corners with [room] between them and the waves, one after the other. */
    fun corners(room: Double = 0.0): List<Point> = WaveCorner.entries.map {
        place(
            if (it.isAtEnd) along.endInclusive + room else along.start - room,
            if (it.isRight) across.endInclusive + room else across.start - room,
        )
    }
}

/** The highest place of the frame on the board, in its middle. */
internal val WaveFrame.top: Point
    get() = corners().let { all -> Point((all.minOf { it.x } + all.maxOf { it.x }) / 2, all.minOf { it.y }) }

/** A corner of a frame around waves, seen along the track. */
internal enum class WaveCorner(val isAtEnd: Boolean, val isRight: Boolean) {
    START_LEFT(false, false),
    END_LEFT(true, false),
    END_RIGHT(true, true),
    START_RIGHT(false, true),
}

/** The pull at the [corner] of the [frame] around the waves of [net], which was taken hold of at [from]. */
internal class WavePull(
    private val job: WaveJob,
    private val net: Int,
    private val frame: WaveFrame,
    private val corner: WaveCorner,
    private val from: Point,
) {
    private val waves = job.waves

    /** How high the waves are at this side of the track. */
    private val height: Double
        get() {
            val edge = if (corner.isRight) frame.across.endInclusive else -frame.across.start
            return (edge - frame.reach).takeIf { it >= STEP } ?: waves.mostAmplitude.toDouble()
        }

    /** Goes on [to] there: along the track the waves begin or end elsewhere, and across it they get another height. */
    fun carry(to: Point) {
        val far = frame.farOf(to) - frame.farOf(from)
        val out = (frame.outOf(to) - frame.outOf(from)) * if (corner.isRight) 1 else -1
        val (start, end) = frame.along.start to frame.along.endInclusive
        val begins = if (corner.isAtEnd) start else minOf(start + far, end - LEAST)
        val ends = if (corner.isAtEnd) maxOf(end + far, start + LEAST) else end
        job.places += net to Segment(frame.place(begins, 0.0), frame.place(ends, 0.0))
        // A pull along the track is never quite straight.
        job.waves = if (abs(out) < STEP) {
            job.waves.copy(mostAmplitude = waves.mostAmplitude)
        } else {
            job.waves.copy(mostAmplitude = maxOf(((height + out) / STEP).roundToInt() * STEP, waves.leastAmplitude))
        }
    }

    private companion object {
        /** What the height goes by, in nanometres, as that of its field. */
        const val STEP = 50_000

        /** The shortest way that waves are asked for on. */
        const val LEAST = 200_000.0
    }
}

/** The pull that begins at [at], which is near a corner that has [room] to the waves, or null where none is. */
internal fun WaveJob.pullAt(at: Point, room: Double): WavePull? = frames
    .flatMap { (net, frame) -> frame.corners(room).zip(WaveCorner.entries) { place, corner -> Triple(place, corner, net to frame) } }
    .minByOrNull { (place) -> place.squaredDistance(at) }
    ?.takeIf { (place) -> place.squaredDistance(at) <= room * room * NEAR }
    ?.let { (_, corner, of) -> WavePull(this, of.first, of.second, corner, at) }

/** How near a corner a pull begins: the square of so many times its room to the waves. */
private const val NEAR = 2.25

private fun Point.squaredDistance(other: Point): Long = (this - other).squaredLength

/** The frames around the waves that are on this board and were not on the one [before]. */
internal fun Board.waveFrames(before: Board, places: Map<Int, Segment>): Map<Int, WaveFrame> = buildMap {
    val old = before.all<TrackSegment>().toList()
    for (made in all<Generator>().filter { made -> before.handles[made.id]?.let(before.items::get) != made }) {
        val pattern = TuningPattern.of(made)
        val net = pattern?.let { nets.find(it.net) } ?: continue
        val tracks = made.members.mapNotNull { id -> handles[id]?.let { items[it] as? Track } }
        frameOf(pattern, tracks.filter { track -> !track.isStraightOn(old) }, isPulled = net in places)?.let { put(net, it) }
    }
}

/** Keeps those [before] of nets that were pulled to where there is no room for waves, so that they can be pulled back. */
internal fun Map<Int, WaveFrame>.keeping(before: Map<Int, WaveFrame>, places: Map<Int, Segment>): Map<Int, WaveFrame> {
    val gone = places.filterKeys { it !in this }.mapNotNull { (net, place) ->
        before[net]?.let { net to it.copy(along = it.farOf(place.a)..maxOf(it.farOf(place.a), it.farOf(place.b))) }
    }
    return this + gone
}

/** The frame around the [waves] of [pattern]. Where that [isPulled] it begins and ends as it was asked to, and else with the waves. */
private fun frameOf(pattern: TuningPattern, waves: List<Track>, isPulled: Boolean): WaveFrame? {
    if (waves.isEmpty() || pattern.start == pattern.end) return null
    val partner = pattern.partnerLine.takeIf { pattern.mode == TuneMode.PAIR }
    val middle = partner?.let { (it[0] - pattern.start) / 2 } ?: Point.ZERO
    val edge = pattern.trackWidth / 2.0
    val bare = WaveFrame(
        Segment(pattern.start + middle, pattern.end + middle),
        0.0..0.0,
        0.0..0.0,
        if (partner == null) edge else edge + pattern.trackWidth + pattern.gap,
    )
    val places = waves.flatMap { listOfNotNull(it.start, it.end, (it as? TrackArc)?.mid) }
    val (far, out) = places.map(bare::farOf) to places.map(bare::outOf)
    return bare.copy(
        along = if (isPulled) 0.0..bare.farOf(bare.line.b) else far.min() - edge..far.max() + edge,
        across = out.min() - edge..out.max() + edge,
    )
}

/** Whether this is a piece of one of the tracks that were there [before], as between the waves. */
private fun Track.isStraightOn(before: List<TrackSegment>): Boolean = this is TrackSegment && before.any {
    it.net == net && it.layer == layer && it.isNear(start) && it.isNear(end)
}

/** Whether [point] lies on the middle line of this. */
private fun TrackSegment.isNear(point: Point): Boolean = Segment(start, end).distanceTo(point) <= ON_IT

/** So near, in nanometres, is on a line. */
private const val ON_IT = 1_000

/** Draws the [frame] around waves, with [room] to them, and what it is pulled by at its corners. */
internal fun DrawScope.drawWaveFrame(frame: WaveFrame, room: Double, eye: FlatEye, accent: Color) {
    val corners = frame.corners(room).map { at(it, eye) }
    val path = Path().also { it.addPolygon(corners) }
    drawPath(path, accent, FRAME_FILL)
    drawPath(path, accent, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
    for (corner in corners) {
        drawHandle(corner, 10.dp.toPx(), VIEW.surface)
        drawHandle(corner, 8.dp.toPx(), Color.White)
    }
}

private fun DrawScope.drawHandle(at: Offset, size: Float, colour: Color) =
    drawRoundRect(colour, at - Offset(size / 2, size / 2), Size(size, size), CornerRadius(1.5.dp.toPx()))

/** How strongly what is in a frame around waves is tinted. */
private const val FRAME_FILL = 0.1f
