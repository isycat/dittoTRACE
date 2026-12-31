package dittotrace.app

import com.isycat.compose.ditto.Ray
import com.isycat.compose.ditto.Vec3
import dittotrace.painting.SolidMesh
import dittotrace.painting.SolidPainting
import dittotrace.painting.SolidPart
import kotlin.math.abs

/** Those of these parts that [ray] meets, the nearest first, whether anything lies before them or not. */
internal fun List<SolidPart>.along(ray: Ray): List<SolidPart> =
    mapNotNull { part -> if (ray.meets(part)) ray.wayTo(part.mesh)?.let { it to part } else null }.sortedBy { it.first }.map { it.second }

/** The first of [parts] that [ray] meets, or null where the board lies before it. */
internal fun SolidPainting.firstOf(parts: List<SolidPart>, ray: Ray): SolidPart? {
    val part = parts.along(ray).firstOrNull() ?: return null
    val toBoard = ray.wayTo(board) ?: return part
    return part.takeIf { checkNotNull(ray.wayTo(it.mesh)) <= toBoard }
}

/** Whether this goes through the box around [part]. */
private fun Ray.meets(part: SolidPart): Boolean {
    var first = 0.0
    var last = Double.MAX_VALUE
    for ((axis, range) in listOf(
        Vec3.X to (part.low.x to part.high.x),
        Vec3.Y to (part.low.y to part.high.y),
        Vec3.Z to (part.low.z to part.high.z),
    )) {
        val start = from dot axis
        val speed = way dot axis
        val (one, other) = range
        if (speed == 0.0) {
            if (start < one || start > other) return false
        } else {
            val (near, far) = ((one - start) / speed to (other - start) / speed).let { (a, b) -> minOf(a, b) to maxOf(a, b) }
            first = maxOf(first, near)
            last = minOf(last, far)
        }
    }
    return first <= last
}

/** How far along this the first triangle of [mesh] is, or null where it goes past all of them. */
private fun Ray.wayTo(mesh: SolidMesh): Double? {
    fun corner(i: Int): Vec3 = (mesh.indices[i] * SolidMesh.NUMBERS).let { at ->
        fun number(axis: Int) = Float.fromBits(mesh.corners[at + axis]).toDouble()
        Vec3(number(0), number(1), number(2))
    }
    var nearest: Double? = null
    for (i in mesh.indices.indices step CORNERS) {
        val way = wayTo(corner(i), corner(i + 1), corner(i + 2)) ?: continue
        if (nearest == null || way < nearest) nearest = way
    }
    return nearest
}

/** How far along this it meets the triangle of [a], [b] and [c], or null. After Möller and Trumbore. */
private fun Ray.wayTo(a: Vec3, b: Vec3, c: Vec3): Double? {
    val one = b - a
    val other = c - a
    val across = way cross other
    val size = one dot across
    if (abs(size) < FLAT) return null
    val start = from - a
    val u = (start dot across) / size
    val turned = start cross one
    val v = (way dot turned) / size
    return ((other dot turned) / size).takeIf { u >= 0 && v >= 0 && u + v <= 1 && it >= 0 }
}

private const val CORNERS = 3
private const val FLAT = 1e-12
