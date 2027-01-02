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
import dittotrace.painting.BoardType
import dittotrace.painting.FlatEye
import dittotrace.painting.FlatMesh
import dittotrace.painting.Showing
import dittotrace.painting.ground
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
    val away = sketch?.away ?: (choice.tracks.second + run?.copper?.away.orEmpty())
    val hidden = document.drawings.away
    val pulled = document.tools.sketcher.puller.pulled
    val gone = remember(open, whole, away, hidden, pulled.keys) { whole + open.tracksOf(away) + hidden + pulled.keys }
    val were = remember(open, gone, sketch?.net) { sketch?.let { open.tracksThatMakeWay(gone, it) }.orEmpty() }
    val moving = open.groundWhile(document.tools, gone, sight.showing)
    val table = document.drawings.table
    val signs = remember(open, hidden) { open.signs(hidden) }
    val asked = document.leftovers.litOn(open)
    val litNets = (document.tools.job as? EqualJob)?.lit ?: choice.nets
    val triangles = remember(painting, sight.showing, lit, asked, choice.items, choice.pad, litNets, gone, moving != null) {
        val chosen = if (table == null && choice.pad == null) choice.items + open.tracksOn(litNets) else emptySet()
        val standsOut = asked + open.footprintsOf(lit?.onBoard.orEmpty()) + chosen
        painting.triangles(sight.showing.copy(hasFace = moving == null), standsOut, gone)
    }
    val areas = remember(open, choice.items, choice.pad, asked) { open.edgesOf(choice) + open.edgesOfAreas(asked) }
    val pads = remember(open, litNets) { open.padsOn(litNets) }
    val carried = remember(painting, sight.showing, whole) { painting.coloured(whole, sight.showing) }
    val isTrackInHand = remember(open, choice.items) { choice.items.any { open.view.board.items.find(it)?.isTrackOrVia == true } }
    val links = open.linksShown(document, run?.left)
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
            drawPieces(document, eye, isTrackInHand)
            sketch?.let { drawMadeWay(were, it.wanted, eye) }
            drawTable(document, signs, eye, accent)
            drawVariant(document, eye, amber, accent)
            if (sight.hasNetNames) netNames.draw(this, sight.showing, eye, gone)
            drawWhole(carried, painting, way, eye)
            val dashes = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))
            for ((colour, ends) in links) {
                drawPoints(ends.map { at(it, eye) }, PointMode.Lines, colour, 1.dp.toPx(), pathEffect = dashes)
            }
            drawEdges(areas, way, eye, accent, isFilled = choice.pad != null)
            drawEdges(pads, Point.ZERO, eye, accent, isFilled = true)
            drawUnderWay(document.tools, sight.roomAround, eye, accent)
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
private fun OpenBoard.linksShown(document: DesignDocument, left: StillToRoute?): List<Pair<Color, List<Point>>> {
    val sight = document.sight
    val choice = document.tools.choice
    val hasAll = sight.hasAllLinks || (document.tools.job as? AutoJob)?.isOfChosen == false
    val nets = choice.nets + document.tools.route?.takeIf { it.sketch != null }?.nets.orEmpty()
    // The last lines stay until the next ones are there, so that nothing flickers.
    val missing by produceState(emptyList<MissingLink>(), this) { value = withContext(Background) { this@linksShown.missing } }
    val links = left?.links ?: missing
    val (signals, power) = sight.signalLinks to sight.powerLinks
    fun strengthOf(net: Int) = if (net in powerNets) power else signals
    val shown = remember(this, links, choice.items, nets, hasAll, signals > 0, power > 0) {
        when {
            signals == 0 && power == 0 -> emptyList()
            hasAll -> links
            else -> links.of(choice.items, nets)
        }.filter { strengthOf(it.net) > 0 }
    }
    return remember(this, shown, choice.items, choice.carrying, choice.carried, signals, power, sight.hasGroupColours) {
        shown
            .endsWhile(choice.items, choice.carried) { rules.facts.connectivity.value }
            .map { (net, points) ->
                linkColour(net, sight.hasGroupColours).let { it.copy(alpha = it.alpha * strengthOf(net) / HUNDRED) } to points
            }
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

/** The handles of the lines around the board and its cut-outs. */
private fun Board.edges(): Set<Int> =
    buildSet { items.forEach { handle, item -> if (item is BoardShape && item.layer == Layer.EDGE_CUTS) add(handle) } }

private fun DrawScope.drawTable(document: DesignDocument, signs: List<Sign>, eye: FlatEye, accent: Color) {
    if (document.sight.showing.run { Layer.DRAWINGS !in hidden && shows(BoardType.DRAWINGS) }) drawSigns(signs, eye)
    drawTableFrame(document, eye, accent)
}

/** The shapes of the [things] in the hand with their colours. */
private fun BoardPainting.coloured(things: Set<Int>, showing: Showing) =
    shapes(things, showing).map { (coat, shape) -> Color(coat.colour or OPAQUE).copy(alpha = coat.opacity) to pathOf(shape) }

/** The grid around the board, whose dots end where the board begins. */
@Composable
private fun gridOf(painting: BoardPainting, pitch: Int, opacity: Float): Grid =
    remember(painting, pitch, opacity) { Grid(pitch, opacity, painting.ground) }

/** What is seen of a board at first: all of it, or room for one of a usual size where it is empty. */
private fun OpenBoard.shownFirst(): Extent =
    view.box.takeIf { it.width > 0 && it.height > 0 } ?: Extent(-ROOM / 2, -ROOM / 2, ROOM / 2, ROOM / 2)

/** How much of an empty board is seen at first, 100 mm. */
private const val ROOM = 100_000_000

/** Draws the tracks that are not on the board yet: those of a route, or else those that follow what is carried or that a run has laid. */
private fun DrawScope.drawPieces(document: DesignDocument, eye: FlatEye, isTrackInHand: Boolean) {
    val (layer, showing) = document.sight.layer to document.sight.showing
    val sketch = document.tools.route?.sketch
    if (sketch != null) return draw(sketch.pieces, layer, eye, showing)
    draw(document.tools.choice.tracks.first, layer, eye, showing, isTrackInHand)
    draw((document.tools.job as? AutoJob)?.copper?.pieces.orEmpty(), layer, eye, showing, isInHand = false)
}

/** Draws what the tool in the hand and the job that is open have so far. */
private fun DrawScope.drawUnderWay(tools: BoardTools, room: Double, eye: FlatEye, accent: Color) {
    drawMeasured(tools, eye)
    (tools.job as? AutoJob)?.let { drawAuto(it, eye, accent) }
    (tools.job as? WaveJob)?.frames?.values?.forEach { drawWaveFrame(it, room, eye, accent) }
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

/** The edges of the areas among [handles]. */
private fun OpenBoard.edgesOfAreas(handles: Set<Int>): List<Polygon> = handles.mapNotNull { (view.board.items.find(it) as? Zone)?.outline }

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

private const val HUNDRED = 100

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

/** Draws the area that is traced. What is not connected afterwards is only still to route, and drawn as ever. */
private fun DrawScope.drawAuto(job: AutoJob, eye: FlatEye, accent: Color) {
    if (job.isInArea) job.area?.let { (from, to) -> drawFrame(at(from, eye), at(to, eye), accent) }
}

/** Draws the frame around what is to be chosen. */
internal fun DrawScope.drawFrame(first: Offset, second: Offset, accent: Color) {
    val area = Rect(minOf(first.x, second.x), minOf(first.y, second.y), maxOf(first.x, second.x), maxOf(first.y, second.y))
    drawRect(accent.copy(alpha = 0.12f), area.topLeft, area.size)
    drawRect(accent, area.topLeft, area.size, style = Stroke(1.dp.toPx()))
}
