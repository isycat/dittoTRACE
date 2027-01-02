package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import dittotrace.board.connectivity.Cluster
import dittotrace.board.rules.RuleBook
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PlacedItem
import dittotrace.board.view.ViaItem
import dittotrace.geometry.Point
import dittotrace.geometry.Polyline
import dittotrace.geometry.squaredDistanceTo
import dittotrace.model.Layer
import dittotrace.model.Uuid
import dittotrace.routing.LinkedItem
import dittotrace.routing.RouteRefusal
import dittotrace.routing.RouteSizes
import dittotrace.routing.RoutedArc
import dittotrace.routing.RoutedItem
import dittotrace.routing.RoutedSegment
import dittotrace.routing.RoutedVia
import dittotrace.routing.Router
import dittotrace.routing.RoutingSettings
import dittotrace.routing.SizeChoices
import dittotrace.routing.Solid
import dittotrace.routing.ViaLine
import dittotrace.routing.bundleStarts
import dittotrace.routing.changes
import dittotrace.routing.endsInVia
import dittotrace.routing.near
import dittotrace.routing.sizes
import dittotrace.routing.startPair
import dittotrace.routing.startSeveral
import dittotrace.routing.startTrack
import dittotrace.routing.switchLayer
import dittotrace.routing.toggleVia
import kotlin.math.sqrt

/**
 * Where a route is now, for the view to draw: the [pieces] that it puts on the board, and those that it takes [away]. [left] is how far
 * it is from its end straight to the nearest copper of its net that it isn't joined to yet, or null where there is none.
 */
internal class RouteSketch(
    val net: Int,
    val layer: Layer,
    val pieces: List<RoutePiece>,
    val away: Set<Uuid>,
    val left: Double?,
    val count: Int = 1,
    /** How many tracks of other nets make way for it. */
    val moved: Int = 0,
    /** Where it was to end, or null where it does. */
    val wanted: Point? = null,
)

/** How tracks go that are routed together: with [gap] between them, or as close as the rules allow where that is null. */
internal data class Together(val gap: Int? = null, val vias: ViaLine = ViaLine.ROW)

/** How many tracks are routed at once, as the tool calls it. [id] is that of its key. */
internal enum class RouteWay(val id: String, val title: String, private val symbol: () -> ImageVector) {
    SINGLE("route", "Single track", { TraceIcons.Tracks }),
    PAIR("pair", "Pair of tracks", { ToolIcons.Pair }),
    SEVERAL("several", "Several at once", { ToolIcons.Several }),
    ;

    val icon: ImageVector get() = symbol()
}

/**
 * A straight or bent piece of a track on [layer] through [points], or a via where that is null. It [isOwn] if it is of the net that is
 * routed, and not pushed aside by it.
 */
internal class RoutePiece(val layer: Layer?, val points: List<Point>, val width: Int, val isOwn: Boolean, val hole: Int = 0)

/**
 * Routes a track by hand. The first press starts on what is there, each further one keeps the way so far, and one on something of the same
 * net ends it. What is made is one step, whatever number of corners it has.
 */
internal class RouteTool(
    rules: RuleBook,
    val way: RouteWay = RouteWay.SINGLE,
    val chosen: List<PlacedItem> = emptyList(),
    /** The nets of which several tracks start where they are nearest to the first press. */
    var chosenNets: Set<Int> = emptySet(),
) {
    internal val router = Router(rules)

    /** The nets that are routed. */
    val nets: Set<Int> get() = router.nets.toSet()

    /** The track under way, or null where none is. */
    var sketch: RouteSketch? by mutableStateOf(null)
        private set

    /** Why the last press didn't start a track, in words, or null where it did. */
    var refusal: String? by mutableStateOf(null)

    var settings: RoutingSettings by mutableStateOf(router.settings)
        private set
    var choices: SizeChoices by mutableStateOf(SizeChoices())
        private set

    /** The width of the next piece and the size of the next via: those chosen, or else those that the rules give. */
    val sizes: RouteSizes get() = router.sizes(choices, start?.item, router.layer, start?.at ?: pointer)

    var together: Together by mutableStateOf(Together())
        private set

    /** The layer that the track goes on on from the via that its end has now, or null where it stays on its own. */
    private var next: Layer? by mutableStateOf(null)

    /** The layer that was chosen for what comes next of the track. */
    val layer: Layer get() = next ?: router.layer

    /** What the net has that the track isn't joined to yet. */
    private var goals: List<Point> = emptyList()
    var hasFixed = false
        private set
    private var pointer = Point.ZERO
    private var start: Start? = null

    /** Where the pointer was last moved to and how far it reached, while nothing else has changed the track since. */
    private var lastMove: Pair<Point, Int>? = null

    private class Start(val at: Point, val item: RoutedItem?)

    /** The rules with the board that the tool works on. */
    val rules: RuleBook get() = router.book

    /** Goes on with a later state of the board, as after another edit or an undo. A track under way is dropped. */
    fun sync(rules: RuleBook) {
        if (rules === router.book) return
        router.sync(rules)
        end()
    }

    fun change(settings: RoutingSettings) {
        router.settings = settings
        this.settings = settings
        follow()
    }

    fun change(together: Together) {
        this.together = together
        router.bundle?.let {
            it.gap = together.gap
            it.viaLine = together.vias
        }
        follow()
    }

    fun choose(choices: SizeChoices) {
        this.choices = choices
        if (start == null) return
        resize()
        follow()
    }

    /**
     * Hears a press at [at], where things up to [reach] away count as hit. Gives the board with the track where this press ended it.
     * [layer] is the one worked on: a track starts there if what is under the pointer is there too, and else where that is.
     */
    fun press(at: Point, reach: Int, layer: Layer): RuleBook? {
        if (!router.isRouting) {
            begin(at, reach, layer)
            return null
        }
        lastMove = null
        val target = targetAt(at, reach)
        val place = target?.placeNear(at) ?: at
        router.move(place, target)
        val isDone = router.fix(place, target)
        hasFixed = true
        pointer = place
        if (isDone) return finish()
        if (!router.endsInVia) goOnOnNext()
        sketch = sketched()
        return null
    }

    /** A pointer that rests is told of again each time the view is laid out, as after each new [sketch]. That must not make another one. */
    fun move(to: Point, reach: Int) {
        if (!router.isRouting || lastMove == to to reach) return
        lastMove = to to reach
        val target = targetAt(to, reach)
        pointer = target?.placeNear(to) ?: to
        router.move(pointer, target)
        sketch = sketched()
    }

    /** Keeps what was fixed of the track and ends it. Null where nothing was. */
    fun finish(): RuleBook? {
        val result = if (hasFixed) router.apply { commit() }.book else null
        drop()
        return result
    }

    /** Drops the track under way. Whether there was one. */
    fun drop(): Boolean {
        val wasRouting = router.isRouting
        router.stop()
        end()
        return wasRouting
    }

    /** Puts a via at the end of the track, or takes it back. */
    fun putVia() {
        router.toggleVia()
        next = null
        follow()
    }

    /**
     * Has the track go on on [layer]: at once where what it goes on from is there too, as a via, and else from a via that its end gets. That
     * comes with the pointer and stays where the next press is.
     */
    fun goOnOn(layer: Layer) {
        if (!router.isRouting || layer == this.layer) return
        val isSwitched = !router.endsInVia && router.switchLayer(layer)
        if (isSwitched) {
            resize()
        } else {
            next = layer.takeIf { it != router.layer }
            if (router.endsInVia != (next != null)) router.toggleVia()
        }
        follow()
    }

    /** Goes on on the layer that was chosen, from the via that was just fixed. */
    private fun goOnOnNext() {
        val layer = next ?: return
        next = null
        if (router.switchLayer(layer)) resize()
    }

    /** Asks again for the sizes, which are others on another layer. */
    private fun resize() {
        val start = start ?: return
        router.resize(router.sizes(choices, start.item, router.layer, start.at))
    }

    private fun begin(at: Point, reach: Int, layer: Layer) {
        if (way == RouteWay.SEVERAL) return beginSeveral(at, layer)
        val number = router.numbers.number(layer)
        val near = router.near(at, reach).filter { it.isRoutable }
        val item = near.minWithOrNull(
            compareBy({
                number !in it.layers
            }, { it is RoutedSegment }, { it.placeNear(at).squaredDistanceTo(at) }),
        )
        val on = if (item == null || number in item.layers) layer else router.numbers.layer(item.layers.start)
        val place = item?.placeNear(at) ?: at
        val sizes = router.sizes(choices, item, on, place)
        val refused = if (way == RouteWay.PAIR) router.startPair(place, item, on, sizes) else router.startTrack(place, item, on, sizes)
        refusal = refused?.words()
        if (refused != null) return
        start = Start(place, item)
        goals = goalsFrom(place)
        hasFixed = false
        pointer = place
        follow()
    }

    /** Starts a track at each pad, via and track that was chosen when the tool was taken, or on each chosen net. */
    private fun beginSeveral(at: Point, layer: Layer) {
        val starts = router.bundleStarts(if (chosenNets.isEmpty()) chosen else rules.nearestOf(chosenNets, at, layer), layer, choices)
        val refused = if (starts.size < 2) null else router.startSeveral(starts, layer, together.gap)
        refusal = if (starts.size < 2) "Press the pads of two or more nets first" else refused?.words()
        if (!router.isRouting) return
        router.bundle?.viaLine = together.vias
        start = Start(at, null)
        hasFixed = false
        pointer = at
        follow()
    }

    private fun end() {
        lastMove = null
        next = null
        sketch = null
        start = null
        goals = emptyList()
        hasFixed = false
    }

    private fun follow() {
        if (!router.isRouting) return
        lastMove = null
        router.move(pointer)
        sketch = sketched()
    }

    private fun goalsFrom(place: Point): List<Point> {
        val net = router.nets.firstOrNull() ?: return emptyList()
        val clusters = rules.facts.connectivity.value.wiring(net).clusters
        fun Cluster.joints() = nodes.flatMap { it.joints }
        val own = clusters.minByOrNull { cluster -> cluster.joints().minOfOrNull(place::squaredDistanceTo) ?: Long.MAX_VALUE }
        return clusters.filter { it !== own }.flatMap { it.joints() }
    }

    /** What the track could end on: something of its net that isn't where it started. */
    private fun targetAt(at: Point, reach: Int): RoutedItem? {
        val number = router.numbers.number(router.layer)
        return router.near(at, reach)
            .filter { it.net in router.nets && it.net > 0 && number in it.layers && it !== start?.item && it.parent != null }
            .minByOrNull { it.placeNear(at).squaredDistanceTo(at) }
    }

    private fun sketched(): RouteSketch? {
        val changes = router.changes() ?: return null
        val pieces = changes.added.mapNotNull { it.piece(router) } + changes.heads.flatMap { line ->
            val track = RoutePiece(router.numbers.layer(line.layers.start), line.path.corners(), line.width, isOwn = true)
            listOfNotNull(track.takeIf { it.points.size > 1 }, line.via?.piece(router))
        }
        val end = changes.heads.lastOrNull()?.path?.corners()?.lastOrNull() ?: pointer
        val left = goals.minOfOrNull(end::squaredDistanceTo)?.let { sqrt(it.toDouble()) }
        val moved = changes.added.filter { it.net !in router.nets && it is LinkedItem }.distinctBy { it.net }.size
        val wanted = pointer.takeIf { router.nets.size == 1 && it.squaredDistanceTo(end) > SAME_PLACE }
        return RouteSketch(router.nets.firstOrNull() ?: 0, router.layer, pieces, changes.removed, left, router.nets.size, moved, wanted)
    }

    private companion object {
        /** The square of how near, in nanometres, two places are one. */
        const val SAME_PLACE = 1_000_000L

        fun RouteRefusal.words(): String = when (this) {
            RouteRefusal.NOTHING_THERE -> "There is nothing to start on"
            RouteRefusal.UNPLATED_HOLE -> "The hole has no copper to join"
            RouteRefusal.KEEPOUT -> "No tracks are allowed there"
            RouteRefusal.TEXT -> "There is a text"
            RouteRefusal.TOO_CLOSE -> "Too close to something for a track"
            RouteRefusal.NO_DELAYS -> "The net has no tuning profile for this layer"
            RouteRefusal.GAP_TOO_NARROW -> "The gap of the pair is less than the board allows"
            RouteRefusal.NO_PARTNER -> "The net has no partner here"
            RouteRefusal.NOT_POSSIBLE -> "No track can start there"
        }
    }
}

/** Has the track under way go on on [layer], which is then to be seen. */
internal fun DesignDocument.routeOn(layer: Layer) {
    val tool = tools.route ?: return
    tool.goOnOn(layer)
    sight.show(listOf(layer), isShown = true)
    tool.sketch?.let { sight.workOn(it.layer) }
}

/** What the view draws of this, on [router], or null where that is nothing. */
internal fun RoutedItem.piece(router: Router): RoutePiece? = when (this) {
    is RoutedSegment -> RoutePiece(router.numbers.layer(layers.start), listOf(segment.a, segment.b), width, net in router.nets)
    is RoutedArc -> RoutePiece(router.numbers.layer(layers.start), arc.toPolyline().corners(), width, net in router.nets)
    is RoutedVia -> RoutePiece(null, listOf(at), form.diameters.max(), net in router.nets, form.drill)
    else -> null
}

private fun Polyline.corners(): List<Point> = indices.map(::get)

/** What of each of the [nets] is nearest to [at] and can start a track on [layer]. */
private fun RuleBook.nearestOf(nets: Set<Int>, at: Point, layer: Layer): List<PlacedItem> {
    val nearest = HashMap<Int, PlacedItem>()
    facts.view.forEach { item ->
        val parts = if (item is FootprintItem) item.pads else listOfNotNull(item as? ViaItem)
        for (part in parts) {
            if (part.net !in nets || layer !in part.layers) continue
            val last = nearest[part.net]
            val away = part.box.center.squaredDistanceTo(at)
            if (last == null || away < last.box.center.squaredDistanceTo(at)) nearest[part.net] = part
        }
    }
    return nearest.values.toList()
}

private fun RoutedItem.placeNear(at: Point): Point = when (this) {
    is RoutedSegment -> segment.nearestPoint(at)
    is RoutedVia -> this.at
    is Solid -> this.at
    else -> (0 until anchorCount).map(::anchor).minByOrNull { it.squaredDistanceTo(at) } ?: at
}

/**
 * The net that a press at [at] adds to those that several tracks are routed for: that of a pad or via on [layer] which is not among
 * them yet. Null where the press begins the tracks, or goes on with them.
 */
internal fun RouteTool.netToAdd(at: Point, reach: Int, layer: Layer): Int? {
    if (way != RouteWay.SEVERAL || router.isRouting || chosen.isNotEmpty()) return null
    val number = router.numbers.number(layer)
    val pads = router.near(at, reach).filter { it.isRoutable && it !is RoutedSegment && number in it.layers && it.parent != null }
    val net = pads.minByOrNull { it.placeNear(at).squaredDistanceTo(at) }?.net?.takeIf { it > 0 && it !in chosenNets }
    if (net != null) refusal = null
    return net
}
