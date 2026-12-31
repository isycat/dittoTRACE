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
import dittotrace.geometry.CornerMode
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.painting.FlatEye
import dittotrace.painting.LayerColours
import dittotrace.painting.Showing
import dittotrace.routing.RoutingSettings
import dittotrace.routing.SizeChoices
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Draws [pieces] of tracks and vias over the board. Those on the layer that is [worked] on lie over the others. */
internal fun DrawScope.draw(pieces: List<RoutePiece>, worked: Layer, eye: FlatEye, showing: Showing) {
    fun pixels(length: Int) = (length / eye.units / eye.scale).toFloat()
    val (vias, tracks) = pieces.partition { it.layer == null }
    for (track in tracks.sortedBy { it.layer == worked }) {
        val path = Path()
        track.points.map { at(it, eye) }.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
        val stroke = Stroke(pixels(track.width), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(path, Color(showing.colours[track.layer!!] or OPAQUE), style = stroke)
    }
    for (via in vias) {
        drawCircle(Color(LayerColours.RING or OPAQUE), pixels(via.width) / 2, at(via.points.single(), eye))
        drawCircle(Color(LayerColours.HOLE or OPAQUE), pixels(via.hole) / 2, at(via.points.single(), eye))
    }
}

/** Where [point] of the board is in this view. */
internal fun DrawScope.at(point: Point, eye: FlatEye): Offset =
    eye.placeOf(point).let { (right, down) -> Offset(center.x + right.toFloat(), center.y + down.toFloat()) }

/** What makes a colour cover what is under it. */
internal const val OPAQUE = 0xFF shl 24

private enum class Corners { MITERED, ROUND, FREE }

/** What holds for the track under way: its layer and width, how it turns, and how far it has come. */
@Composable
internal fun RoutePanel(tool: RouteTool, sketch: RouteSketch, onChange: (RoutingSettings) -> Unit) = PropertyRows {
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
            onChange(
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
    SwitchRow("Push tracks aside", settings.pushes, { onChange(settings.withPush(it)) })
    SwitchRow("Tidy loops", settings.removesLoops, { onChange(settings.copy(removesLoops = it)) })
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
