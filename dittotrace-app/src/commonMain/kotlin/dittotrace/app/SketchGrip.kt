package dittotrace.app

import dittotrace.geometry.Point

/** By what all that is picked of a sketch is moved together, and where that stands: the shared part draws it. */
internal sealed interface SketchGrip {
    val at: Point

    /** One edge: by its middle [at], where it runs [along], and as [path] says in all. */
    class Edge(override val at: Point, val along: Pair<Double, Double>, val path: List<Point>) : SketchGrip

    /** More than one point or one edge: by the middle of all of it. */
    class Whole(override val at: Point) : SketchGrip
}

/** What of [picks] can be moved: points and curves. */
private fun movable(picks: List<SketchPick>) = picks.filter { it is SketchPick.End || it is SketchPick.Curve }

/** By what [picks] are moved; null for a single point, which shows its ways, and where nothing of them can move. */
internal fun SketchScene.gripOf(picks: List<SketchPick>): SketchGrip? {
    val picked = movable(picks)
    val single = picked.singleOrNull()
    if (single is SketchPick.End || picked.none(::canGo)) return null
    if (single is SketchPick.Curve) return curves.find { it.id == single.id }?.path?.let(::edgeGrip)
    val all = picked.flatMap { pick ->
        when (pick) {
            is SketchPick.Curve -> curves.find { it.id == pick.id }?.path.orEmpty()
            is SketchPick.End -> listOfNotNull(pointOf(pick)?.at)
            else -> emptyList()
        }
    }
    return SketchGrip.Whole(Point(middle(all.map { it.x }), middle(all.map { it.y })))
}

private fun SketchScene.canGo(pick: SketchPick): Boolean = when (pick) {
    is SketchPick.End -> pointOf(pick)?.ways.orEmpty().isNotEmpty()
    is SketchPick.Curve -> shape(pick.id)?.isLocked == false && canMove(pick.id)
    else -> false
}

private fun middle(all: List<Int>): Int = ((all.min().toLong() + all.max()) / 2).toInt()

/** The place halfway along [path], and which way it runs there. */
private fun edgeGrip(path: List<Point>): SketchGrip? {
    var left = path.zipWithNext { a, b -> a.distance(b) }.sum() / 2
    for ((a, b) in path.zipWithNext()) {
        val long = a.distance(b)
        if (long > 0 && left <= long) {
            val share = left / long
            val way = b.x.toDouble() - a.x to b.y.toDouble() - a.y
            return SketchGrip.Edge(Point((a.x + way.first * share).toInt(), (a.y + way.second * share).toInt()), way, path)
        }
        left -= long
    }
    return null
}

/** What is pulled where all of [picks] go together, held at [from]; null where nothing of them can move. */
internal fun SketchScene.pullOf(picks: List<SketchPick>, from: Point): SketchPull? {
    val picked = movable(picks)
    if (picked.none(::canGo)) return null
    picked.singleOrNull()?.let { return pullOf(it, from) }
    val whole = picked.filterIsInstance<SketchPick.Curve>().mapTo(LinkedHashSet()) { it.id }
    val places = picked.filterIsInstance<SketchPick.End>().flatMapTo(LinkedHashSet()) { pointOf(it)?.members.orEmpty() }
    return PlacesPull(board.withEndsHeld(whole + places.map { it.id }).first, whole, places, from)
}

/** By what all that is picked is moved together now, or null while a tool draws or a size is typed too. */
internal val Sketcher.grip: SketchGrip? get() = open.grip.takeIf { kind == null && measure.asked == null }

/** Begins to pull all that is picked together, pressed at [at]. Whether it did. */
internal fun Sketcher.liftPicked(at: Point): Boolean = open.scene?.let { puller.grab(it, open.picks.all, at) } == true
