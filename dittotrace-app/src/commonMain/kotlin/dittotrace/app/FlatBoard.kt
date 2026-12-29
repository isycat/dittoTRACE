package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.ditto3d.renderer.OverlayVertices
import dittotrace.board.BoardItem
import dittotrace.board.Track
import dittotrace.board.TrackArc
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.geometry.Point
import dittotrace.geometry.Polygon
import dittotrace.geometry.PolygonSet
import dittotrace.model.Uuid
import dittotrace.painting.BoardPainting
import dittotrace.painting.FlatEye
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A board seen by [eyes] straight from the front or the back, with what is being routed or carried, and what is still to be routed. The
 * [hand] is told through which of them it looks.
 */
@Composable
internal fun FlatBoard(open: OpenBoard, document: DesignDocument, modifier: Modifier, eyes: FlatSight, hand: (FlatSight) -> FlatHand) {
    val sight = document.sight
    val painting = open.painting
    val lit = document.sheets.lit
    val choice = document.tools.choice
    val sketch = document.tools.route?.sketch
    val whole = choice.carrying?.whole.orEmpty()
    val auto = (document.tools.job as? AutoJob)?.copper ?: NewCopper.NONE
    val away = sketch?.away ?: (choice.tracks.second + auto.away)
    val gone = remember(open, whole, away) { whole + open.tracksOf(away) }
    val triangles = remember(painting, sight.showing, lit, choice.items, gone) {
        val standsOut = open.footprintsOf(lit?.onBoard.orEmpty()) + choice.items
        OverlayVertices(painting.triangles(sight.showing, standsOut, gone), version = nextVersion())
    }
    val areas = remember(open, choice.items) {
        choice.items.mapNotNull { (open.view.board.items.find(it) as? Zone)?.outline }
    }
    val carried = remember(painting, sight.showing, whole) {
        painting.shapes(whole, sight.showing).map { (colour, shape) -> Color(colour or OPAQUE) to painting.pathOf(shape) }
    }
    // The last lines stay until the next ones are there, so that nothing flickers.
    val missing by produceState(emptyList<MissingLink>(), open) { value = withContext(Dispatchers.Default) { open.missing } }
    val links =
        remember(open, missing, choice.items, choice.carrying, choice.carried, sight.links, sight.hasPowerLinks, sight.hasGroupColours) {
            missing.shown(sight.links, choice.items)
                .filter { sight.hasPowerLinks || it.net !in open.powerNets }
                .endsWhile(choice.items, choice.carried) { open.rules.facts.connectivity.value }
                .map { (net, points) -> open.linkColour(net, sight.hasGroupColours) to points }
        }
    val accent = Ditto.colors.primary
    val amber = Ditto.colors.warning
    val writer = rememberTextMeasurer()
    FlatView(
        FlatPicture(painting, triangles),
        eyes,
        modifier,
        hand = remember(document, eyes) { hand(eyes) },
        over = { eye ->
            val way = choice.carried ?: Point.ZERO
            draw(sketch?.pieces ?: (choice.tracks.first + auto.pieces), sight.layer, eye, sight.showing)
            if (sight.hasNetNames) drawNetNames(open.view, sight.showing, eye, gone, writer)
            drawWhole(carried, painting, way, eye)
            for ((colour, ends) in links) drawPoints(ends.map { at(it, eye) }, PointMode.Lines, colour, 1.dp.toPx())
            drawEdges(areas, way, eye, accent)
            document.tools.measure?.line?.let { (from, to) ->
                drawLine(ON_COPPER, at(from, eye), at(to, eye), 2.dp.toPx(), StrokeCap.Round)
                for (end in listOf(from, to)) drawCircle(ON_COPPER, 4.dp.toPx(), at(end, eye))
            }
            document.tools.put?.let { drawPlaces(it, eye, accent) }
            (document.tools.job as? AutoJob)?.let { drawAuto(it, eye, accent, amber) }
            (document.tools.job as? SwapJob)?.outlines()?.forEach { drawOutline(it, eye, accent) }
            choice.frame?.let { (from, to) -> drawFrame(at(from, eye), at(to, eye), accent) }
        },
    ) { width, height -> FlatEye.around(open.view.box, width, height, sight.showing.isFromBack) }
}

/** How a connection that is missing is drawn. */
private val LINK = Color(0xB3D8D6EA)

/** What a line for the [net] is drawn in: the colour that its net group was given, if those are to be seen. */
private fun OpenBoard.linkColour(net: Int, isOfGroup: Boolean): Color {
    val own = rules.facts.netClass(net).values.boardColor
    if (!isOfGroup || own.isUnspecified) return LINK
    return Color(own.red.toFloat(), own.green.toFloat(), own.blue.toFloat(), LINK.alpha)
}

/** The handles of the tracks and vias with these [ids]. */
private fun OpenBoard.tracksOf(ids: Set<Uuid>): Set<Int> = if (ids.isEmpty()) {
    emptySet()
} else {
    buildSet {
        view.board.items.forEach { handle, item -> if (item.isTrackOrVia && item.id in ids) add(handle) }
    }
}

internal val BoardItem.isTrackOrVia: Boolean get() = this is Track || this is TrackArc || this is Via

/** [shape] in millimetres from where the painting has its middle. */
private fun BoardPainting.pathOf(shape: PolygonSet): Path = Path().also { path ->
    path.fillType = PathFillType.EvenOdd
    for (polygon in shape.polygons) {
        for (line in polygon.contours) {
            for (i in line.indices) {
                val x = (line[i].x / FlatEye.BOARD_UNITS - fromX).toFloat()
                val y = (line[i].y / FlatEye.BOARD_UNITS - fromY).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
    }
}

/** Draws the shapes of what is carried, [way] from where they are on the board. */
private fun DrawScope.drawWhole(shapes: List<Pair<Color, Path>>, painting: BoardPainting, way: Point, eye: FlatEye) {
    val unit = (1 / eye.scale).toFloat()
    withTransform({
        translate(
            center.x + ((painting.fromX + way.x / eye.units - eye.x) * unit * if (eye.isFromBack) -1 else 1).toFloat(),
            center.y + ((painting.fromY + way.y / eye.units - eye.y) * unit).toFloat(),
        )
        scale(if (eye.isFromBack) -unit else unit, unit, Offset.Zero)
    }) {
        for ((colour, path) in shapes) drawPath(path, colour)
    }
}

/** Draws the edges of the [areas] that are chosen, [way] from where they are on the board. */
private fun DrawScope.drawEdges(areas: List<Polygon>, way: Point, eye: FlatEye, accent: Color) {
    for (line in areas.flatMap { it.contours }) {
        val path = Path()
        path.addPolygon(line.indices.map { at(line[it] + way, eye) })
        drawPath(path, accent, style = Stroke(2.dp.toPx()))
    }
}

private fun Path.addPolygon(corners: List<Offset>) {
    corners.forEachIndexed { i, corner -> if (i == 0) moveTo(corner.x, corner.y) else lineTo(corner.x, corner.y) }
    close()
}

/** Draws the places that were pressed for something new, on to the pointer, and closed where it goes around an area. */
private fun DrawScope.drawPlaces(tool: PutTool, eye: FlatEye, accent: Color) {
    val places = (tool.points + listOfNotNull(tool.pointer)).map { at(it, eye) }
    drawPoints(places, PointMode.Polygon, accent, 2.dp.toPx())
    if (tool.kind.shape == PutShape.AREA && places.size > 2) drawLine(accent.copy(alpha = 0.5f), places.last(), places.first(), 1.dp.toPx())
    for (place in places) drawCircle(accent, 4.dp.toPx(), place)
}

/** Draws the area that is traced, and the connections that could not be made. */
private fun DrawScope.drawAuto(job: AutoJob, eye: FlatEye, accent: Color, amber: Color) {
    if (job.isInArea) job.area?.let { (from, to) -> drawFrame(at(from, eye), at(to, eye), accent) }
    for (joint in job.missing) {
        val (from, to) = at(joint.from.at, eye) to at(joint.to.at, eye)
        drawLine(amber, from, to, 2.dp.toPx(), StrokeCap.Round)
        for (end in listOf(from, to)) drawCircle(amber, 4.dp.toPx(), end)
    }
}

/** Draws the frame around what is to be chosen. */
internal fun DrawScope.drawFrame(first: Offset, second: Offset, accent: Color) {
    val area = Rect(minOf(first.x, second.x), minOf(first.y, second.y), maxOf(first.x, second.x), maxOf(first.y, second.y))
    drawRect(accent.copy(alpha = 0.12f), area.topLeft, area.size)
    drawRect(accent, area.topLeft, area.size, style = Stroke(1.dp.toPx()))
}
