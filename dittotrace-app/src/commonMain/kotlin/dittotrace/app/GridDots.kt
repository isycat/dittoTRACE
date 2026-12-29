package dittotrace.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.GridLook
import com.isycat.compose.ditto.gridLine
import dittotrace.geometry.Point
import dittotrace.geometry.PolygonSet
import dittotrace.painting.FlatEye
import kotlin.math.ceil

/** The points that things come to, [pitch] apart, as strong as [opacity] says, and what of them has none as something [covered] lies there, such as a board. */
internal class Grid(val pitch: Int, val opacity: Float, val covered: PolygonSet = PolygonSet())

/** Draws the dots of [grid] as [eye] sees them, fewer of them where they would be too close together. */
internal fun DrawScope.drawGrid(grid: Grid, eye: FlatEye) {
    val strength = GridLook.strong(grid.opacity)
    if (strength <= 0) return
    val cell = grid.pitch.toLong() * coarser(grid.pitch / eye.units / eye.scale, APART.toPx().toDouble())
    val from = eye.pointAt(-size.width / 2.0, -size.height / 2.0)
    val to = eye.pointAt(size.width / 2.0, size.height / 2.0)
    val columns = dotsBetween(minOf(from.x, to.x), maxOf(from.x, to.x), cell)
    val rows = dotsBetween(minOf(from.y, to.y), maxOf(from.y, to.y), cell)
    val dots = columns.flatMap { x -> rows.map { y -> at(Point(x, y), eye) } }

    fun draw() = drawPoints(dots, PointMode.Points, VIEW.gridLine, DOT.toPx(), StrokeCap.Round, alpha = strength)
    if (grid.covered.isEmpty()) return draw()
    clipPath(pathOf(grid.covered, eye), ClipOp.Difference) { draw() }
}

/** [shape] as [eye] sees it, with its holes. */
internal fun DrawScope.pathOf(shape: PolygonSet, eye: FlatEye, way: Point = Point.ZERO): Path = Path().also { path ->
    path.fillType = PathFillType.EvenOdd
    for (line in shape.polygons.flatMap { it.contours }) path.addPolygon(line.indices.map { at(line[it] + way, eye) })
}

/** Every how many points a dot stands, where points are [apart] pixels from each other and dots are to be at least [least]: 1, 2, 5, 10 ... */
internal fun coarser(apart: Double, least: Double): Long {
    var tens = 1L
    while (true) {
        for (step in STEPS) if (apart * tens * step >= least) return tens * step
        tens *= TEN
    }
}

private fun dotsBetween(from: Int, to: Int, cell: Long): List<Int> =
    generateSequence(ceil(from.toDouble() / cell).toLong() * cell) { it + cell }.takeWhile { it <= to }.map(Long::toInt).toList()

private val STEPS = listOf(1, 2, 5)
private const val TEN = 10

/** How far dots are apart at least, and how large one is. */
private val APART = 16.dp
private val DOT = 2.dp
