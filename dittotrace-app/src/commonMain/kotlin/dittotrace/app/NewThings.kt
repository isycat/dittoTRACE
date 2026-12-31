package dittotrace.app

import dittotrace.board.Barcode
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.Constraint
import dittotrace.board.Dimension
import dittotrace.board.Drill
import dittotrace.board.Footprint
import dittotrace.board.GeneratedTable
import dittotrace.board.Group
import dittotrace.board.ItemKey
import dittotrace.board.Nets
import dittotrace.board.Pad
import dittotrace.board.PadShape
import dittotrace.board.PadStack
import dittotrace.board.RuleArea
import dittotrace.board.TeardropStyle
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.board.generators.ViaStack
import dittotrace.board.generators.ViaStitch
import dittotrace.board.generators.netAt
import dittotrace.board.generators.newGenerator
import dittotrace.board.generators.withViaStack
import dittotrace.board.generators.withViaStitch
import dittotrace.board.tables.withNewTable
import dittotrace.drawing.Figure
import dittotrace.drawing.Graphic
import dittotrace.drawing.Stroke
import dittotrace.drawing.StyledText
import dittotrace.geometry.Point
import dittotrace.geometry.Polygon
import dittotrace.geometry.Polyline
import dittotrace.geometry.Transform
import dittotrace.model.Layer
import dittotrace.model.LayerSet
import dittotrace.model.LibraryId
import dittotrace.model.Uuid
import dittotrace.model.copperStack
import dittotrace.painting.BoardType
import dittotrace.project.boardSettings
import dittotrace.routing.Router
import dittotrace.routing.RoutingSettings
import dittotrace.routing.startDrag
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A board with something new on it, or why that can't be there, in words. */
internal class Put(val board: Board?, val refusal: String? = null)

/** Puts [board] in the place of the one there is, as one step by that [name], and chooses what is new on it. */
internal fun DesignDocument.keepNew(name: String, board: Board) {
    val before = openBoard?.view?.board?.items
    tools.choice.keep(name, board)
    val new = HashSet<Int>()
    board.items.forEach { handle, item -> if (item !is Constraint && item !is Group && before?.contains(handle) == false) new += handle }
    tools.choice.choose(new)
}

/** Puts new things on the board of [open], on the side of [layer], which is worked on. [net] is the one that is chosen, if one is. */
internal class NewThings(
    private val open: OpenBoard,
    private val layer: Layer,
    private val net: Int?,
    private val routing: RoutingSettings = RoutingSettings(),
) {
    private val board get() = open.view.board
    private val copper: List<Layer> = board.layers.enabled.copper.copperStack()
    private val isOnBack get() = layer == copper.last()

    /** The copper that an area goes on: the layer that is worked on, or that of its side where that has none, as the outline. */
    private val poured: Layer
        get() = when {
            layer in copper -> layer
            layer.isBack -> copper.last()
            else -> copper.first()
        }
    private val print get() = if (isOnBack) Layer.BACK_SILK else Layer.FRONT_SILK

    fun put(kind: PutKind, points: List<Point>): Put {
        val at = points.first()
        return when (kind) {
            PutKind.VIA -> withRoom(via(at))
            PutKind.LASER_VIA -> laserVia(at)
            PutKind.VIA_STACK -> viaStack(at)
            PutKind.STITCHES -> stitches(points)
            PutKind.COPPER -> with(area(points).copy(net = netOfArea(points)).let { it.withStyle(it.style) })
            PutKind.KEEP_OUT -> with(area(points).copy(rule = RuleArea(forbidsFills = true)))
            PutKind.TEXT -> with(BoardText(Uuid.random(), StyledText("Text", open.defaults.text(print).format(isOnBack)), at, print))
            PutKind.BARCODE -> with(barcode(at))
            PutKind.HOLE -> with(hole(at))
            PutKind.HOLE_TABLE -> table(GeneratedTable.Holes(hasTotals = false), at)
            PutKind.LAYER_TABLE -> table(GeneratedTable.Stack, at)
            PutKind.DIMENSION, in PutKind.DRAWN -> error("This is sketched")
            else -> error("Nothing puts $kind")
        }
    }

    /** The types of what a tool for [kind] draws, and the layers it draws on. */
    fun drawnBy(kind: PutKind): Pair<List<BoardType>, List<Layer>> = when (kind) {
        PutKind.VIA, PutKind.LASER_VIA, PutKind.VIA_STACK, PutKind.STITCHES -> listOf(BoardType.VIAS) to listOf(poured)
        PutKind.COPPER, PutKind.KEEP_OUT -> listOf(BoardType.COPPER_AREAS) to listOf(poured)
        PutKind.HOLE -> listOf(BoardType.PADS) to emptyList()
        PutKind.HOLE_TABLE, PutKind.LAYER_TABLE -> listOf(BoardType.DRAWINGS) to listOf(Layer.DRAWINGS)
        PutKind.DIMENSION -> listOf(BoardType.DRAWINGS) to listOf(Layer.DRAWINGS)
        PutKind.TEXT, PutKind.BARCODE -> listOf(BoardType.DRAWINGS) to listOf(print)
        else -> if (layer == Layer.EDGE_CUTS) emptyList<BoardType>() to listOf(layer) else listOf(BoardType.DRAWINGS) to listOf(print)
    }

    private fun barcode(at: Point) =
        Barcode(Uuid.random(), at, print, open.board.name, size = Point(CODE, CODE), textHeight = open.defaults.text(print).size.y)

    private fun with(item: BoardItem) = with(listOf(item))

    private fun with(items: List<BoardItem>) = Put(board.edited { items.forEach { add(it) } })

    /**
     * The board with [via] where the rules let it be: what is in the way moves aside where tracks push, unless that parts a net, and else
     * the via goes to the nearest place that is free.
     */
    private fun withRoom(via: Via): Put {
        val ways = listOf(routing, routing.withPush(false)).distinct()
        return Put(ways.firstNotNullOfOrNull { way -> dragged(via, way)?.takeIf { !it.partsNets(via.net) } } ?: return Put(null, NO_ROOM))
    }

    private fun Board.partsNets(but: Int): Boolean {
        val before = open.rules.facts.connectivity.value
        val after = open.rules.after(this).facts.connectivity.value
        return nets.table.handles.asList().any { it != but && after.wiring(it).gaps.size > before.wiring(it).gaps.size }
    }

    /** The board with [via] as the router drags it to its place from far off, by which it keeps to the rules, or null where it can't. */
    private fun dragged(via: Via, way: RoutingSettings): Board? {
        val far = Point(via.at.x - FAR, via.at.y - FAR)
        val rules = open.rules.after(board.edited { add(via.copy(at = far)) })
        val router = Router(rules, way.copy(keepsViolations = false))
        val placed = rules.facts.board.handleOf(via.id)?.let { rules.facts.view[ItemKey(it)] }
        if (placed == null || router.startDrag(far, listOf(placed)) != null) return null
        val isDone = router.move(via.at) && router.fix(via.at, isLast = true)
        val made = if (isDone) router.commit() else null
        router.stop()
        val at = made?.all<Via>()?.find { it.id == via.id }?.at ?: return null
        return made.takeIf { hypot((at.x - via.at.x).toDouble(), (at.y - via.at.y).toDouble()) <= NEAR }
    }

    private fun Board.handleOf(id: Uuid): Int? {
        var found: Int? = null
        items.forEach { handle, item -> if (item.id == id) found = handle }
        return found
    }

    private fun netUnder(at: Point) = open.view.netAt(at, LayerSet.ALL_COPPER).takeIf { it != Nets.NONE } ?: net ?: Nets.NONE

    private fun round(diameter: Int, drill: Int) = PadStack(PadShape(size = Point(diameter, diameter)), Drill(Point(drill, drill)))

    /** One of the size that vias of its net have. */
    private fun via(at: Point): Via {
        val net = netUnder(at)
        val usual = open.rules.facts.netClass(net).values
        val diameter = usual.viaDiameter?.takeIf { it > 0 } ?: DIAMETER
        val drill = usual.viaDrill?.takeIf { it > 0 } ?: DRILL
        return Via(Uuid.random(), at, round(diameter, drill), net = net, isFree = true)
    }

    /** From the side that is worked on to the copper next to it. */
    private fun laserVia(at: Point): Put {
        if (copper.size < LAYERS_FOR_LASER) return Put(null, "A laser via needs a board with inner layers")
        val via = via(at).copy(stack = round(LASER_DIAMETER, LASER_DRILL), kind = Via.Kind.MICRO)
        val last = copper.lastIndex
        return withRoom(
            if (isOnBack) via.copy(first = copper[last - 1], last = copper[last]) else via.copy(first = copper[0], last = copper[1]),
        )
    }

    private fun viaStack(at: Point): Put {
        if (copper.size < LAYERS_FOR_LASER) return Put(null, "A stack of vias needs a board with inner layers")
        val stack = if (isOnBack) {
            ViaStack(at, copper[copper.lastIndex - 2], copper.last())
        } else {
            ViaStack(at, copper.first(), copper[2])
        }
        return Put(open.rules.withViaStack(stack, newGenerator(ViaStack.TYPE, "Stacked vias"), netUnder(at)))
    }

    private fun stitches(points: List<Point>): Put {
        val net = netOfArea(points)
        if (net == Nets.NONE) return Put(null, "Select something of the net to stitch first")
        val stitch = ViaStitch(Polyline(points, closed = true), board.nets.name(net))
        val made = open.rules.withViaStitch(stitch, newGenerator(ViaStitch.TYPE, "Stitches"))
        val hasMore = made.items.size > board.items.size + 1
        return if (hasMore) Put(made) else Put(null, "There is no room for a via in it")
    }

    private fun area(points: List<Point>) = Zone(
        Uuid.random(),
        Polygon(Polyline(points, closed = true)),
        LayerSet.of(poured),
        style = NewAreas.of(open.project.boardSettings(open.board)),
    )

    /** The net that is chosen, or that of what is under its first corner, or else ground. */
    private fun netOfArea(points: List<Point>): Int = net
        ?: open.view.netAt(points.first(), LayerSet.of(poured)).takeIf { it != Nets.NONE }
        ?: GROUNDS.firstNotNullOfOrNull(board.nets::find)
        ?: Nets.NONE

    /** [figure] on the outline of the board where that is worked on, and else on the print. */
    fun drawn(figure: Figure): BoardShape {
        val on = if (layer == Layer.EDGE_CUTS) layer else print
        return BoardShape(Uuid.random(), Graphic(figure, Stroke(open.defaults.line(on))), on)
    }

    /** A hole for a screw of 3 mm, which the schematic doesn't have. */
    private fun hole(at: Point): Footprint {
        val pad = Pad(Uuid.random(), "", Pad.Kind.HOLE, Point.ZERO, round(SCREW, SCREW), LayerSet.ALL_COPPER or MASKS)
        val attributes = setOf(Footprint.Attribute.BOARD_ONLY, Footprint.Attribute.NOT_IN_BOM, Footprint.Attribute.NOT_IN_POSITION_FILES)
        return Footprint(
            Uuid.random(),
            LibraryId("", "Hole"),
            Layer.FRONT_COPPER,
            Transform(at),
            pads = listOf(pad),
            attributes = attributes,
        )
    }

    private fun table(source: GeneratedTable.Source, at: Point): Put = open.rules.facts.withTable(source, at)

    companion object {
        /** Turns the teardrops of the pads and vias among [items] on or off, or those of the whole [board] where that is empty. */
        fun withTeardrops(board: Board, items: Set<Int>): Board {
            val found = HashMap<Int, BoardItem>()
            board.items.forEach { handle, item -> if (items.isEmpty() || handle in items) found[handle] = item }
            val styles = found.values.flatMap { item ->
                when (item) {
                    is Footprint -> item.pads.map { it.teardrops }
                    is Via -> listOf(item.teardrops)
                    else -> emptyList()
                }
            }
            val isOn = !styles.all(TeardropStyle::isOn)
            return board.edited {
                for ((handle, item) in found) {
                    if (item is Via) set(handle, item.copy(teardrops = item.teardrops.copy(isOn = isOn)))
                    if (item is Footprint) {
                        set(handle, item.copy(pads = item.pads.map { it.copy(teardrops = it.teardrops.copy(isOn = isOn)) }))
                    }
                }
            }
        }

        private val MASKS = LayerSet.of(Layer.FRONT_MASK) or LayerSet.of(Layer.BACK_MASK)
        private val GROUNDS = listOf("GND", "/GND")
        private const val NO_ROOM = "There is no room for a via here"
        private const val FAR = 500_000_000

        /** How far from where it was put a via may end. */
        private const val NEAR = 5_000_000
        private const val LAYERS_FOR_LASER = 4
        private const val DIAMETER = 600_000
        private const val DRILL = 300_000
        private const val LASER_DIAMETER = 300_000
        private const val LASER_DRILL = 100_000
        private const val SCREW = 3_200_000
        private const val CODE = 8_000_000
    }
}
