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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.ItemKey
import dittotrace.board.NetItem
import dittotrace.board.Track
import dittotrace.board.TrackArc
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PlacedItem
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.Point
import dittotrace.geometry.Polygon
import dittotrace.geometry.PolygonSet
import dittotrace.model.Layer
import dittotrace.model.Uuid
import dittotrace.painting.BoardPainting
import dittotrace.painting.FlatEye
import dittotrace.painting.Showing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dittotrace.geometry.Box as Extent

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
    val hidden = document.drawings.away
    val gone = remember(open, whole, away, hidden) { whole + open.tracksOf(away) + hidden }
    val were = remember(open, gone, sketch?.net) {
        sketch?.let { open.tracksThatMakeWay(gone, it) }.orEmpty()
    }
    val table = document.drawings.table
    val signs = remember(open, hidden) { open.signs(hidden) }
    val triangles = remember(painting, sight.showing, lit, choice.items, choice.pad, choice.nets, gone) {
        val standsOut =
            open.footprintsOf(lit?.onBoard.orEmpty()) + if (table == null && choice.pad == null) choice.lit(open) else emptySet()
        painting.triangles(sight.showing, standsOut, gone)
    }
    val areas = remember(open, choice.items, choice.pad) { open.edgesOf(choice) }
    val pads = remember(open, choice.nets) { open.padsOn(choice.nets) }
    val carried = remember(painting, sight.showing, whole) { painting.coloured(whole, sight.showing) }
    // The last lines stay until the next ones are there, so that nothing flickers.
    val missing by produceState(emptyList<MissingLink>(), open) { value = withContext(Dispatchers.Default) { open.missing } }
    val links =
        remember(open, missing, choice.items, choice.carrying, choice.carried, sight.links, sight.hasPowerLinks, sight.hasGroupColours) {
            missing.shown(sight.links, choice.items)
                .filter { sight.hasPowerLinks || it.net !in open.powerNets }
                .endsWhile(choice.items, choice.carried) { open.rules.facts.connectivity.value }
                .map { (net, points) -> open.linkColour(net, sight.hasGroupColours) to points }
        }
    val (accent, amber) = VIEW.primary to VIEW.warning
    val (writer, words) = rememberTextMeasurer() to Ditto.type.body
    val netNames = remember(open.view, writer) { NetNames(open.view, writer) }
    FlatView(
        FlatPicture(painting, triangles),
        eyes,
        modifier,
        hand = remember(document, eyes) { hand(eyes) },
        over = { eye ->
            val way = choice.carried ?: Point.ZERO
            draw(sketch?.pieces ?: (choice.tracks.first + auto.pieces), sight.layer, eye, sight.showing)
            sketch?.let { drawMadeWay(were, it.wanted, eye) }
            drawTable(document, signs, eye, accent)
            drawVariant(document, eye, amber, accent)
            if (sight.hasNetNames) netNames.draw(this, sight.showing, eye, gone)
            drawWhole(carried, painting, way, eye)
            for ((colour, ends) in links) drawPoints(ends.map { at(it, eye) }, PointMode.Lines, colour, 1.dp.toPx())
            drawEdges(areas, way, eye, accent, isFilled = choice.pad != null)
            drawEdges(pads, Point.ZERO, eye, accent, isFilled = true)
            drawUnderWay(document.tools, eye, accent, amber)
            drawPointed(document.tools.pointing, eye, writer, words)
            choice.frame?.let { (from, to) -> drawFrame(at(from, eye), at(to, eye), accent) }
        },
        grid = gridOf(open, sight.snaps.pitch, document.wishes.gridOpacity),
        corner = document.small.corner(document),
    ) { width, height -> FlatEye.around(open.shownFirst(), width, height, sight.showing.isFromBack) }
}

private fun DrawScope.drawTable(document: DesignDocument, signs: List<Sign>, eye: FlatEye, accent: Color) {
    if (Layer.DRAWINGS !in document.sight.showing.hidden) drawSigns(signs, eye)
    drawTableFrame(document, eye, accent)
}

/** The shapes of the [things] in the hand with their colours. */
private fun BoardPainting.coloured(things: Set<Int>, showing: Showing) =
    shapes(things, showing).map { (colour, shape) -> Color(colour or OPAQUE) to pathOf(shape) }

/** The grid around the board. */
@Composable
private fun gridOf(open: OpenBoard, pitch: Int, opacity: Float): Grid =
    remember(open, pitch, opacity) { Grid(pitch, opacity, open.view.board.outlineBox ?: Extent.EMPTY) }

/** What is seen of a board at first: all of it, or room for one of a usual size where it is empty. */
private fun OpenBoard.shownFirst(): Extent =
    view.box.takeIf { it.width > 0 && it.height > 0 } ?: Extent(-ROOM / 2, -ROOM / 2, ROOM / 2, ROOM / 2)

/** How much of an empty board is seen at first, 100 mm. */
private const val ROOM = 100_000_000

/** Draws what the tool in the hand and the job that is open have so far. */
private fun DrawScope.drawUnderWay(tools: BoardTools, eye: FlatEye, accent: Color, amber: Color) {
    drawMeasured(tools, eye)
    tools.put?.let { drawPlaces(it, eye, accent) }
    (tools.job as? AutoJob)?.let { drawAuto(it, eye, accent, amber) }
    tools.job?.outlines.orEmpty().forEach { drawOutline(it, eye, accent) }
}

/** The edges of the areas that are chosen, or of the one pad. */
private fun OpenBoard.edgesOf(choice: BoardChoice): List<Polygon> {
    val pad = choice.chosenPad?.let { view[ItemKey(it.handle, ItemKey.Part.PAD, it.index)] }
        ?: return choice.items.flatMap { handle ->
            when (val item = view.board.items.find(handle)) {
                is Zone -> listOfNotNull(item.outline)
                is BoardShape -> view[ItemKey(handle)]?.edges(item.layer).orEmpty()
                else -> emptyList()
            }
        }
    val layer = pad.layers.firstOrNull { it.isCopper } ?: return emptyList()
    return pad.edges(layer)
}

/** The edges of the pads of [nets], as those are chosen by themselves. None of very many nets, where they would only be in the way. */
private fun OpenBoard.padsOn(nets: Set<Int>): List<Polygon> {
    if (nets.isEmpty() || nets.size > MOST_NETS) return emptyList()
    return view.board.items.handles.flatMap { handle -> (view[ItemKey(handle)] as? FootprintItem)?.pads.orEmpty() }
        .filter { it.net in nets }.flatMap { pad -> pad.layers.firstOrNull { it.isCopper }?.let(pad::edges).orEmpty() }
}

/** The most nets whose pads are lit. */
private const val MOST_NETS = 64

private fun PlacedItem.edges(layer: Layer): List<Polygon> =
    PolygonSet().also { addTo(it, layer, 0, EDGE_ACCURACY, ErrorSide.OUTSIDE) }.polygons

/** How far the drawn edge of a round pad may be from the real one, in nanometres. */
private const val EDGE_ACCURACY = 5_000

/** Those of the tracks [gone] from the board that are not of the net that is routed in [sketch]. */
private fun OpenBoard.tracksThatMakeWay(gone: Set<Int>, sketch: RouteSketch): List<Track> =
    placed(gone).mapNotNull { item -> (item.item as? Track)?.takeIf { it.net != sketch.net } }

/** How strongly a chosen pad is lit, so that its hole still shows. */
private const val PAD_FILL = 0.6f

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

/** The handles of what stands out on [open], as it is chosen itself or its net is. */
private fun BoardChoice.lit(open: OpenBoard): Set<Int> = items + open.tracksOn(nets)

/** The handles of the tracks and vias of [nets]. */
internal fun OpenBoard.tracksOn(nets: Set<Int>): Set<Int> = if (nets.isEmpty()) {
    emptySet()
} else {
    buildSet {
        view.board.items.forEach { handle, item -> if (item.isTrackOrVia && (item as NetItem).net in nets) add(handle) }
    }
}

internal val BoardItem.isTrackOrVia: Boolean get() = this is Track || this is TrackArc || this is Via

/**
 * [shape] in millimetres from where the painting has its middle. Outlines go round one way and holes the other, so that polygons
 * lying over each other, as the lines of a print do, don't cut each other out.
 */
private fun BoardPainting.pathOf(shape: PolygonSet): Path = Path().also { path ->
    path.fillType = PathFillType.NonZero
    for (polygon in shape.polygons) {
        polygon.contours.forEachIndexed { at, line ->
            val isTurned = (line.signedArea >= 0) != (at == 0)
            for (i in if (isTurned) line.indices.reversed() else line.indices) {
                val x = (line[i].x / FlatEye.BOARD_UNITS - fromX).toFloat()
                val y = (line[i].y / FlatEye.BOARD_UNITS - fromY).toFloat()
                if (i == if (isTurned) line.indices.last else 0) path.moveTo(x, y) else path.lineTo(x, y)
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
private fun DrawScope.drawEdges(areas: List<Polygon>, way: Point, eye: FlatEye, accent: Color, isFilled: Boolean) {
    for (line in areas.flatMap { it.contours }) {
        val path = Path()
        path.addPolygon(line.indices.map { at(line[it] + way, eye) })
        if (isFilled) drawPath(path, accent, PAD_FILL)
        drawPath(path, accent, style = Stroke(2.dp.toPx()))
    }
}

private fun Path.addPolygon(corners: List<Offset>) {
    corners.forEachIndexed { i, corner -> if (i == 0) moveTo(corner.x, corner.y) else lineTo(corner.x, corner.y) }
    close()
}

/** Draws the line between the two places that are measured. */
private fun DrawScope.drawMeasured(tools: BoardTools, eye: FlatEye) {
    val (from, to) = tools.measure?.line ?: return
    drawLine(ON_COPPER, at(from, eye), at(to, eye), 2.dp.toPx(), StrokeCap.Round)
    for (end in listOf(from, to)) drawCircle(ON_COPPER, 4.dp.toPx(), at(end, eye))
}

/** Draws the places that were pressed for something new, on to the pointer, and closed where it goes around an area. */
private fun DrawScope.drawPlaces(tool: PutTool, eye: FlatEye, accent: Color) {
    val places = (tool.points + listOfNotNull(tool.pointer)).map { at(it, eye) }
    when (tool.kind) {
        PutKind.RECTANGLE -> if (places.size > 1) drawFrame(places.first(), places.last(), accent)
        PutKind.CIRCLE ->
            if (places.size >
                1
            ) {
                drawCircle(accent, (places.last() - places.first()).getDistance(), places.first(), style = Stroke(2.dp.toPx()))
            }
        else -> drawPoints(places, PointMode.Polygon, accent, 2.dp.toPx())
    }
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
