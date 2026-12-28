package dittotrace.app

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import dittotrace.board.Track
import dittotrace.board.view.BoardView
import dittotrace.geometry.CornerMode
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import dittotrace.painting.LayerColours
import dittotrace.painting.Showing
import dittotrace.routing.SizeChoices
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Draws the track under way over the board. What it pushes away is covered where it was. */
internal fun DrawScope.draw(sketch: RouteSketch, view: BoardView, eye: FlatEye, showing: Showing) {
    fun at(point: Point) = eye.placeOf(point).let { (right, down) -> Offset(center.x + right.toFloat(), center.y + down.toFloat()) }

    fun pixels(length: Int) = (length / eye.units / eye.scale).toFloat()

    fun line(points: List<Point>, width: Int, colour: Color) {
        val path = Path()
        points.map(::at).forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
        drawPath(path, colour, style = Stroke(pixels(width), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    if (sketch.away.isNotEmpty()) {
        for (track in view.board.all<Track>()) {
            if (track.id in sketch.away) line(listOf(track.start, track.end), track.width, Color(LayerColours.HOLE or OPAQUE))
        }
    }
    val (vias, tracks) = sketch.pieces.partition { it.layer == null }
    // The layer that is worked on lies over the others.
    for (track in tracks.sortedBy { it.layer == sketch.layer }) {
        line(track.points, track.width, Color(showing.colours[track.layer!!] or OPAQUE))
    }
    for (via in vias) {
        drawCircle(Color(LayerColours.RING or OPAQUE), pixels(via.width) / 2, at(via.points.single()))
        drawCircle(Color(LayerColours.HOLE or OPAQUE), pixels(via.hole) / 2, at(via.points.single()))
    }
}

private const val OPAQUE = 0xFF shl 24

private enum class Corners { MITERED, ROUND, FREE }

/** What holds for the track under way: its layer and width, how it turns, and how far it has come. */
@Composable
internal fun RoutePanel(tool: RouteTool, sketch: RouteSketch) = PropertyRows {
    val settings = tool.settings
    PropertyRow("Layer") { Text(nameOf(sketch.layer)) }
    val choices = tool.choices
    val sizes = tool.sizes
    PropertyRow("Width") {
        SizeField(sizes.trackWidth, "Width") { tool.choose(choices.copy(trackWidth = it, followsTrack = false)) }
    }
    val via = SizeChoices.ViaSize(sizes.via.diameters.max(), sizes.via.drill)
    PropertyRow("Via") {
        SizeField(via.diameter, "Size of the via") { if (it > via.drill) tool.choose(choices.copy(via = via.copy(diameter = it))) }
        SizeField(via.drill, "Size of its hole") { if (it < via.diameter) tool.choose(choices.copy(via = via.copy(drill = it))) }
    }
    val corners = when {
        settings.isFreeAngle -> Corners.FREE
        settings.cornerMode == CornerMode.ROUNDED_45 -> Corners.ROUND
        else -> Corners.MITERED
    }
    PropertyRow("Corners") {
        SegmentedChoice(listOf(Choice(Corners.MITERED, "45°"), Choice(Corners.ROUND, "Round"), Choice(Corners.FREE, "Free")), corners, {
            tool.change(
                settings.copy(
                    isFreeAngle = it == Corners.FREE,
                    cornerMode = if (it ==
                        Corners.ROUND
                    ) {
                        CornerMode.ROUNDED_45
                    } else {
                        CornerMode.MITERED_45
                    },
                ),
            )
        })
    }
    SwitchRow("Push tracks aside", settings.pushes, { tool.change(settings.withPush(it)) })
    SwitchRow("Tidy loops", settings.removesLoops, { tool.change(settings.copy(removesLoops = it)) })
    PropertyRow("So far") { Text(millimetres(sketch.length)) }
    PropertyRow("Left") { Text(millimetres(sketch.left ?: 0.0)) }
}

/** A field for a [size] of the board, in millimetres. */
@Composable
private fun RowScope.SizeField(size: Int, name: String, onSet: (Int) -> Unit) = NumberField(
    size / FlatEye.BOARD_UNITS,
    { if (it > 0) onSet((it * FlatEye.BOARD_UNITS).roundToInt()) },
    name,
    Modifier.weight(1f),
    unit = Measure.Millimetres,
    step = SIZE_STEP,
)

private const val SIZE_STEP = 0.05

/** How long the pieces of the net under way are together. */
internal val RouteSketch.length: Double
    get() = pieces.filter { it.isOwn }.sumOf { piece ->
        piece.points.zipWithNext { a, b -> hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()) }.sum()
    }
