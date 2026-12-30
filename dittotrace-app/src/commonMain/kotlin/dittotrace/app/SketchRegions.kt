package dittotrace.app

import dittotrace.board.BoardShape
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import kotlin.math.atan2
import kotlin.math.roundToInt

/** What a region is known by while its curves move: the curves around it with the way each runs, and which of those that have the same it is. */
internal data class RegionName(val around: Set<Pair<Uuid, Boolean>>, val number: Int)

/** An area that curves of a sketch close in, inside the first of [loops] and outside the others. */
internal class SketchRegion(val name: RegionName, val loops: List<List<Point>>) {
    fun holds(at: Point): Boolean = loops.count { it.surrounds(at) } % 2 == 1
}

/**
 * The regions that [shapes] enclose, as dittoCAD finds them: curves that cross cut each other there, a curve with a loose end encloses
 * nothing, and what lies inside a region is a hole in it and a region too.
 */
internal fun regionsOf(shapes: List<BoardShape>): List<SketchRegion> {
    val loops = RegionLines(shapes).loops()
    val faces = loops.filter { it.area > 0 }.sortedBy { it.area }
    val holes = loops.filter { it.area < 0 }.groupBy { hole ->
        faces.find {
            it.part != hole.part &&
                it.corners.surrounds(hole.corners.first())
        }
    }
    val names = HashMap<Set<Pair<Uuid, Boolean>>, Int>()
    return faces.map { face ->
        val number = names.getOrElse(face.around) { 0 }
        names[face.around] = number + 1
        SketchRegion(RegionName(face.around, number), listOf(face.corners) + holes[face].orEmpty().map { it.corners })
    }
}

/** A way round along lines: with a positive [area] round what it encloses, else round the outside of all that hangs together in [part]. */
private class RegionLoop(val corners: List<Point>, val around: Set<Pair<Uuid, Boolean>>, val part: Int) {
    val area: Double = corners.indices.sumOf { index ->
        val (a, b) = corners[index] to corners[(index + 1) % corners.size]
        (a.x - corners[0].x).toDouble() * (b.y - corners[0].y) - (b.x - corners[0].x).toDouble() * (a.y - corners[0].y)
    }
}

/** A straight piece of the curve [of] from [from] to [to], [isAlong] the way that curve runs. */
private class RegionLine(val from: Point, val to: Point, val of: Uuid, val isAlong: Boolean) {
    val angle: Double = atan2(to.y.toDouble() - from.y, to.x.toDouble() - from.x)
    lateinit var back: RegionLine
}

/** The curves of [shapes] as straight pieces, cut wherever they meet. */
private class RegionLines(shapes: List<BoardShape>) {
    private class Piece(val from: Point, val to: Point, val of: Uuid) {
        val left = minOf(from.x, to.x)
        val right = maxOf(from.x, to.x)
        val high = minOf(from.y, to.y)
        val low = maxOf(from.y, to.y)
        val cuts = ArrayList<Point>()
        private val ends = setOf(from, to)

        /** Whether an end of it is one of the [other]'s. */
        fun meets(other: Piece): Boolean = other.from in ends || other.to in ends

        fun corners(): List<Point> = (listOf(from, to) + cuts).distinct()
            .sortedBy { (it.x - from.x).toDouble() * (to.x - from.x) + (it.y - from.y).toDouble() * (to.y - from.y) }
    }

    /** The lines that leave each corner, by their angle. */
    private val leaving: Map<Point, List<RegionLine>>

    init {
        val pieces = withEnds(shapes).flatMap { (id, path) -> path.zipWithNext { a, b -> Piece(a, b, id) } }.filter { it.from != it.to }
        cut(pieces)
        val corners = HashMap<Point, MutableList<RegionLine>>()
        val seen = HashSet<Pair<Point, Point>>()
        for (piece in pieces) {
            for ((a, b) in piece.corners().zipWithNext()) {
                if (!seen.add(a to b) || !seen.add(b to a)) continue
                val (there, back) = RegionLine(a, b, piece.of, true) to RegionLine(b, a, piece.of, false)
                there.back = back
                back.back = there
                corners.getOrPut(a, ::ArrayList) += there
                corners.getOrPut(b, ::ArrayList) += back
            }
        }
        prune(corners)
        leaving = corners.mapValues { (_, lines) -> lines.sortedBy { it.angle } }
    }

    /** The paths of [shapes], each with the ends of others that lie on it as corners of its own. */
    private fun withEnds(shapes: List<BoardShape>): List<Pair<Uuid, List<Point>>> {
        val paths = shapes.map { it to it.figure.path() }
        val ends = paths.flatMap { (_, path) ->
            if (path.isEmpty() ||
                path.first() == path.last()
            ) {
                emptyList()
            } else {
                listOf(path.first(), path.last())
            }
        }.toSet()
        return paths.map { (shape, path) ->
            val on = ends.filter { end -> end !in path && shape.figure.nearest(end)?.let { it.distance(end) <= ON } == true }
            shape.id to on.fold(path) { so, end ->
                val at = (1..so.lastIndex).minBy { end.distanceTo(so[it - 1], so[it]) }
                so.take(at) + end + so.drop(at)
            }
        }
    }

    private fun cut(pieces: List<Piece>) {
        val near = ArrayList<Piece>()
        for (piece in pieces.sortedBy { it.left }) {
            near.removeAll { it.right < piece.left }
            for (other in near) {
                if (other.of == piece.of || other.low < piece.high || other.high > piece.low) continue
                val at = crossing(piece, other) ?: continue
                piece.cuts += at
                other.cuts += at
            }
            near += piece
        }
    }

    private fun crossing(one: Piece, other: Piece): Point? {
        if (one.meets(other)) return null
        val (wide, high) = (one.to.x - one.from.x).toDouble() to (one.to.y - one.from.y).toDouble()
        val (wideOther, highOther) = (other.to.x - other.from.x).toDouble() to (other.to.y - other.from.y).toDouble()
        val turn = wide * highOther - high * wideOther
        if (turn == 0.0) return null
        val (right, down) = other.from.x.toDouble() - one.from.x to other.from.y.toDouble() - one.from.y
        val along = (right * highOther - down * wideOther) / turn
        val alongOther = (right * high - down * wide) / turn
        if (along !in 0.0..1.0 || alongOther !in 0.0..1.0) return null
        return Point((one.from.x + wide * along).roundToInt(), (one.from.y + high * along).roundToInt())
    }

    /** Takes away what has a loose end, on and on. */
    private fun prune(corners: MutableMap<Point, MutableList<RegionLine>>) {
        val loose = ArrayDeque(corners.filterValues { it.size == 1 }.keys)
        while (loose.isNotEmpty()) {
            val line = corners.remove(loose.removeFirst())?.singleOrNull() ?: continue
            val left = corners[line.to] ?: continue
            left -= line.back
            if (left.size == 1) loose += line.to
            if (left.isEmpty()) corners -= line.to
        }
    }

    fun loops(): List<RegionLoop> {
        val parts = parts()
        val gone = HashSet<RegionLine>()
        return leaving.values.flatten().mapNotNull { first ->
            if (first in gone) return@mapNotNull null
            val way = generateSequence(first) { line -> next(line).takeIf { it !== first } }.onEach(gone::add).toList()
            RegionLoop(way.map { it.from }, way.mapTo(HashSet()) { it.of to it.isAlong }, parts.getValue(first.from))
        }
    }

    /** The line that goes on from the end of [line] with nothing between the two on its inside. */
    private fun next(line: RegionLine): RegionLine = leaving.getValue(line.to).let { it[(it.indexOf(line.back) - 1).mod(it.size)] }

    /** Which corners hang together. */
    private fun parts(): Map<Point, Int> {
        val parts = HashMap<Point, Int>()
        for ((number, corner) in leaving.keys.withIndex()) {
            val open = arrayListOf(corner)
            while (open.isNotEmpty()) {
                val one = open.removeLast()
                if (one in parts) continue
                parts[one] = number
                leaving.getValue(one).mapTo(open) { it.to }
            }
        }
        return parts
    }

    private companion object {
        /** Up to so many nanometres off, an end is on a curve. */
        const val ON = 100.0
    }
}

private fun Point.distanceTo(a: Point, b: Point): Double {
    val (wide, high) = (b.x - a.x).toDouble() to (b.y - a.y).toDouble()
    val long = wide * wide + high * high
    val along = if (long == 0.0) 0.0 else (((x - a.x) * wide + (y - a.y) * high) / long).coerceIn(0.0, 1.0)
    return kotlin.math.hypot(a.x + wide * along - x, a.y + high * along - y)
}

private fun List<Point>.surrounds(at: Point): Boolean {
    var isInside = false
    for (index in indices) {
        val (a, b) = this[index] to this[(index + 1) % size]
        if ((a.y > at.y) == (b.y > at.y)) continue
        if (at.x < a.x + (b.x - a.x).toDouble() * (at.y - a.y) / (b.y.toDouble() - a.y)) isInside = !isInside
    }
    return isInside
}
