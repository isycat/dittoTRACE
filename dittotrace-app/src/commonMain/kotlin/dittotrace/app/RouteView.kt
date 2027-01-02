package dittotrace.app

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import dittotrace.board.Track
import dittotrace.geometry.CornerMode
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.painting.FlatEye
import dittotrace.painting.LayerColours
import dittotrace.painting.Showing
import dittotrace.painting.copperLayers
import dittotrace.routing.RouteMode
import dittotrace.routing.RoutingSettings
import dittotrace.routing.SizeChoices
import dittotrace.routing.ViaLine
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Draws [pieces] of tracks and vias over the board. Those on the layer that is [worked] on lie over the others. What is [isInHand] is at
 * its full strength on the other side too, but for tracks that only make way for it.
 */
internal fun DrawScope.draw(pieces: List<RoutePiece>, worked: Layer, eye: FlatEye, showing: Showing, isInHand: Boolean = true) {
    fun pixels(length: Int) = (length / eye.units / eye.scale).toFloat()
    val (vias, tracks) = pieces.partition { it.layer == null }
    for (track in tracks.sortedBy { it.layer == worked }) {
        val layer = checkNotNull(track.layer)
        val isFull = isInHand && track.isOwn
        if (!isFull && showing.strengthOf(layer) == 0) continue
        val path = Path()
        track.points.map { at(it, eye) }.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
        val stroke = Stroke(pixels(track.width).coerceAtLeast(1f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(path, Color((if (isFull) showing.colours[layer] else showing.colourOf(layer)) or OPAQUE), style = stroke)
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
internal fun RoutePanel(tool: RouteTool, sketch: RouteSketch, document: DesignDocument, equal: EqualSpan?) = PropertyRows {
    val tools = document.tools
    val onChange: (RoutingSettings) -> Unit = tools::change
    val settings = tool.settings
    PropertyRow("Layer") { LayerField(tool, document) }
    val choices = tool.choices
    val sizes = tool.sizes
    PropertyRow("Width") {
        SizeField(sizes.trackWidth, "Width") { tool.choose(choices.copy(trackWidth = it, followsTrack = false)) }
    }
    val via = SizeChoices.ViaSize(sizes.via.diameters.max(), sizes.via.drill)
    if (tool.way == RouteWay.SEVERAL) {
        ApartRow(tool) { tools.together = it }
    } else {
        LengthsRow(
            "Via",
            SIZE_AND_DRILL,
            length(via.diameter) { if (it > via.drill) tool.choose(choices.copy(via = via.copy(diameter = it))) },
            length(via.drill) { if (it < via.diameter) tool.choose(choices.copy(via = via.copy(drill = it))) },
        )
    }
    CornersRow(settings, onChange)
    if (tool.way == RouteWay.SEVERAL) {
        PropertyRow("Vias") {
            PanelChoice(listOf(Choice(ViaLine.ROW, "In a row"), Choice(ViaLine.SLANTED, "Slanted")), tool.together.vias, {
                tools.together = tool.together.copy(vias = it)
            })
        }
    }
    InTheWayRows(settings, tools)
    if (tool.way != RouteWay.SEVERAL) {
        SwitchRow("Tidy loops", settings.removesLoops, { onChange(settings.copy(removesLoops = it)) })
    }
    PropertyRow("So far") { MeasuredText(millimetres(sketch.length)) }
    sketch.left?.takeIf { tool.way != RouteWay.SEVERAL }?.let { PropertyRow("Left") { MeasuredText(millimetres(it)) } }
    equal?.takeIf { tool.way != RouteWay.SEVERAL }?.let { EqualSpanRow(it) }
}

/** The layer of what comes next of the track. Another one than now takes a via. */
@Composable
private fun RowScope.LayerField(tool: RouteTool, document: DesignDocument) {
    val colours = document.sight.showing.colours
    val layers = copperLayers(tool.rules.facts.board.layers.copperCount)
    SelectField(
        layers.map { Option(it, nameOf(it), TraceIcons.Swatch, iconColor = Color(colours[it] or OPAQUE)) },
        tool.layer,
        document::routeOn,
        "Layer",
        Modifier.weight(1f),
    )
}

/** How the track turns. */
@Composable
private fun CornersRow(settings: RoutingSettings, onChange: (RoutingSettings) -> Unit) {
    val corners = when {
        settings.isFreeAngle -> Corners.FREE
        settings.cornerMode == CornerMode.ROUNDED_45 -> Corners.ROUND
        else -> Corners.MITERED
    }
    PropertyRow("Corners") {
        PanelChoice(listOf(Choice(Corners.MITERED, "45°"), Choice(Corners.ROUND, "Round"), Choice(Corners.FREE, "Free")), corners, {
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
}

/** What becomes of what is in the way. */
@Composable
private fun InTheWayRows(settings: RoutingSettings, tools: BoardTools) {
    SwitchRow("Push tracks aside", settings.pushes, { tools.togglePush() })
    if (!settings.pushes) {
        PropertyRow("In the way") {
            val isAllowed = settings.mode == RouteMode.MARK_OBSTACLES
            PanelChoice(listOf(Choice(false, "Go round"), Choice(true, "Allow")), isAllowed, {
                tools.change(settings.copy(mode = if (it) RouteMode.MARK_OBSTACLES else RouteMode.WALK_AROUND, keepsViolations = it))
            })
        }
    }
}

/** How far apart tracks are that are routed together. */
@Composable
private fun ApartRow(tool: RouteTool, onChange: (Together) -> Unit) {
    val gap = tool.together.gap
    PropertyRow("Apart") {
        PanelChoice(listOf(Choice(false, "As close as allowed"), Choice(true, "Set")), gap != null, {
            onChange(tool.together.copy(gap = if (it) maxOf(tool.sizes.clearance, LEAST_GAP) else null))
        })
    }
    if (gap != null) PropertyRow("") { SizeField(gap, "Apart") { onChange(tool.together.copy(gap = it)) } }
}

/** What tracks are set apart by at first, where the rules ask for less. */
private const val LEAST_GAP = 200_000

/** Draws thinly where the tracks [were] that make way, and the place that was [wanted] for the end of the route. */
internal fun DrawScope.drawMadeWay(were: List<Track>, wanted: Point?, eye: FlatEye) {
    val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
    for (track in were) drawLine(ON_COPPER, at(track.start, eye), at(track.end, eye), 1.dp.toPx(), pathEffect = dashes)
    if (wanted != null) drawCircle(ON_COPPER, 8.dp.toPx(), at(wanted, eye), style = Stroke(1.dp.toPx(), pathEffect = dashes))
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
