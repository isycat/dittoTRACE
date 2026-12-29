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
import androidx.compose.ui.graphics.PathEffect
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
import dittotrace.board.Board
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
import dittotrace.painting.FlatMesh
import dittotrace.painting.Showing
import dittotrace.painting.ground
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
    val run = document.tools.job as? AutoJob
    val auto = run?.copper ?: NewCopper.NONE
    val away = sketch?.away ?: (choice.tracks.second + auto.away)
    val hidden = document.drawings.away
    val pulled = document.tools.sketcher.puller.pulled
    val gone = remember(open, whole, away, hidden, pulled.keys) { whole + open.tracksOf(away) + hidden + pulled.keys }
    val were = remember(open, gone, sketch?.net) {
        sketch?.let { open.tracksThatMakeWay(gone, it) }.orEmpty()
    }
    val moving = open.groundWhile(document.tools, gone, sight.showing)
    val table = document.drawings.table
    val signs = remember(open, hidden) { open.signs(hidden) }
    val triangles = remember(painting, sight.showing, lit, choice.items, choice.pad, choice.nets, gone, moving != null) {
        val standsOut =
            open.footprintsOf(lit?.onBoard.orEmpty()) + if (table == null && choice.pad == null) choice.lit(open) else emptySet()
        painting.triangles(sight.showing.copy(hasFace = moving == null), standsOut, gone)
    }
    val areas = remember(open, choice.items, choice.pad) { open.edgesOf(choice) }
    val pads = remember(open, choice.nets) { open.padsOn(choice.nets) }
    val carried = remember(painting, sight.showing, whole) { painting.coloured(whole, sight.showing) }
    val links = open.linksShown(sight, choice, run?.left)
    val (accent, amber) = VIEW.primary to VIEW.warning
    val (writer, words) = rememberTextMeasurer() to Ditto.type.body
    val netNames = remember(open.view, writer) { NetNames(open.view, writer) }
    FlatView(
        FlatPicture(painting, triangles, faceWhile(painting, moving, choice.carried, sight.showing)),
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
            val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
            for ((colour, ends) in links) {
                drawPoints(ends.map { at(it, eye) }, PointMode.Lines, colour, 1.dp.toPx(), pathEffect = dashes)
            }
            if (pulled.isEmpty()) drawEdges(areas, way, eye, accent, isFilled = choice.pad != null)
            drawHandles(document.tools, eye, accent)
            drawEdges(pads, Point.ZERO, eye, accent, isFilled = true)
            drawUnderWay(document.tools, eye, accent, amber)
            drawPointed(document.tools.pointing, eye, writer, words)
            choice.frame?.let { (from, to) -> drawFrame(at(from, eye), at(to, eye), accent) }
        },
        grid = gridOf(painting, sight.snaps.pitch, document.wishes.gridOpacity),
        corner = document.small.corner(document),
        hasBackground = document.wishes.hasBackground,
    ) { width, height -> FlatEye.around(open.shownFirst(), width, height, sight.showing.isFromBack) }
}

/** The connections that are missing, as they are seen now, with their colours. While a run is under way they are those [left] by it. */
@Composable
private fun OpenBoard.linksShown(sight: BoardSight, choice: BoardChoice, left: StillToRoute?): List<Pair<Color, List<Point>>> {
    // The last lines stay until the next ones are there, so that nothing flickers.
    val missing by produceState(emptyList<MissingLink>(), this) { value = withContext(Dispatchers.Default) { this@linksShown.missing } }
    val links = left?.links ?: missing
    return remember(this, links, choice.items, choice.carrying, choice.carried, sight.links, sight.hasPowerLinks, sight.hasGroupColours) {
        links.shown(sight.links, choice.items)
            .filter { sight.hasPowerLinks || it.net !in powerNets }
            .endsWhile(choice.items, choice.carried) { rules.facts.connectivity.value }
            .map { (net, points) -> linkColour(net, sight.hasGroupColours) to points }
    }
}

/** What is board while its outline is pulled or carried, which the painting doesn't know, or null while it stays as it is. */
@Composable
private fun OpenBoard.groundWhile(tools: BoardTools, gone: Set<Int>, showing: Showing): PolygonSet? {
    val edges = remember(this) { view.board.edges() }
    if (Layer.EDGE_CUTS in showing.hidden || gone.none { it in edges }) return null
    val pulled = tools.sketcher.puller.pulled
    return remember(this, pulled, gone) {
        when {
            pulled.isNotEmpty() -> tools.sketcher.puller.pull?.now?.ground()
            gone.containsAll(edges) -> painting.ground
            else -> PolygonSet()
        }
    }
}

/** The board itself where it covers this [ground] while that is pulled, or [carried] so far, or null while the painting has it. */
@Composable
private fun faceWhile(painting: BoardPainting, ground: PolygonSet?, carried: Point?, showing: Showing): FlatMesh? =
    remember(painting, ground, carried, showing.colours) { ground?.let { painting.face(it, carried ?: Point.ZERO, showing.colours) } }

/** Draws the points of the one shape that is chosen, while it is not under way. */
private fun DrawScope.drawHandles(tools: BoardTools, eye: FlatEye, accent: Color) {
    val shape = tools.shapes.shape ?: return
    if (tools.choice.carried == null && tools.sketcher.puller.pull == null) drawHandles(shape, eye, accent)
}

/** The handles of the lines around the board and its cut-outs. */
private fun Board.edges(): Set<Int> =
    buildSet { items.forEach { handle, item -> if (item is BoardShape && item.layer == Layer.EDGE_CUTS) add(handle) } }

private fun DrawScope.drawTable(document: DesignDocument, signs: List<Sign>, eye: FlatEye, accent: Color) {
    if (Layer.DRAWINGS !in document.sight.showing.hidden) drawSigns(signs, eye)
    drawTableFrame(document, eye, accent)
}

/** The shapes of the [things] in the hand with their colours. */
private fun BoardPainting.coloured(things: Set<Int>, showing: Showing) =
    shapes(things, showing).map { (colour, shape) -> Color(colour or OPAQUE) to pathOf(shape) }

/** The grid around the board, whose dots end where the board begins. */
@Composable
private fun gridOf(painting: BoardPainting, pitch: Int, opacity: Float): Grid =
    remember(painting, pitch, opacity) { Grid(pitch, opacity, painting.ground) }

/** What is seen of a board at first: all of it, or room for one of a usual size where it is empty. */
private fun OpenBoard.shownFirst(): Extent =
    view.box.takeIf { it.width > 0 && it.height > 0 } ?: Extent(-ROOM / 2, -ROOM / 2, ROOM / 2, ROOM / 2)

/** How much of an empty board is seen at first, 100 mm. */
private const val ROOM = 100_000_000

/** Draws what the tool in the hand and the job that is open have so far. */
private fun DrawScope.drawUnderWay(tools: BoardTools, eye: FlatEye, accent: Color, amber: Color) {
    drawMeasured(tools, eye)
    drawSketch(tools.sketcher, eye, accent)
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
private val LINK = Color(0xFFFFF01F)

/** How strong the colour of a net group is on such a line. */
private const val GROUP_LINK = 0.7f

/** What a line for the [net] is drawn in: the colour that its net group was given, if those are to be seen. */
private fun OpenBoard.linkColour(net: Int, isOfGroup: Boolean): Color {
    val own = rules.facts.netClass(net).values.boardColor
    if (!isOfGroup || own.isUnspecified) return LINK
    return Color(own.red.toFloat(), own.green.toFloat(), own.blue.toFloat(), GROUP_LINK)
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

internal fun Path.addPolygon(corners: List<Offset>) {
    corners.forEachIndexed { i, corner -> if (i == 0) moveTo(corner.x, corner.y) else lineTo(corner.x, corner.y) }
    close()
}

/** Draws the line between the two places that are measured. */
private fun DrawScope.drawMeasured(tools: BoardTools, eye: FlatEye) {
    val (from, to) = tools.measure?.line ?: return
    drawLine(ON_COPPER, at(from, eye), at(to, eye), 2.dp.toPx(), StrokeCap.Round)
    for (end in listOf(from, to)) drawCircle(ON_COPPER, 4.dp.toPx(), at(end, eye))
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
