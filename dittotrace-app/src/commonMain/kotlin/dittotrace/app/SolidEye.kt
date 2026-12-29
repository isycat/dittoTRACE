package dittotrace.app

import androidx.compose.ui.geometry.Offset
import com.isycat.compose.ditto.Ray
import com.isycat.compose.ditto.Sight
import com.isycat.compose.ditto.Turn
import com.isycat.compose.ditto.Vec3
import com.isycat.ditto3d.renderer.Camera
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/** Where a board is looked at from in space: [distance] millimetres back from [middle], through a lens. The front of the board looks up. */
internal data class SolidEye(override val turn: Turn, val middle: Vec3, val distance: Double, val width: Int, val height: Int) : Sight {
    private val place get() = middle - turn.facing * distance

    /** How many pixels a millimetre has that is one millimetre from the eye. */
    private val lens get() = height / 2.0 / tan(HALF_ANGLE)

    override fun at(point: Vec3): Offset? {
        val way = point - place
        val ahead = way dot turn.facing
        if (ahead <= 0) return null
        return Offset(
            (width / 2.0 + (way dot turn.right) / ahead * lens).toFloat(),
            (height / 2.0 - (way dot turn.up) / ahead * lens).toFloat(),
        )
    }

    override fun ray(pixel: Offset): Ray =
        Ray(place, (turn.facing + turn.right * ((pixel.x - width / 2.0) / lens) - turn.up * ((pixel.y - height / 2.0) / lens)).unit)

    /** Turned as if the board were pushed by so many pixels: across about what is up, and else over towards the eye. */
    fun turned(by: Offset): SolidEye {
        val about = turn.right.about(Vec3.Y, -by.x * PER_PIXEL)
        val facing = turn.facing.about(Vec3.Y, -by.x * PER_PIXEL)
        val tipped = facing.about(about, -by.y * PER_PIXEL)
        // Past straight up or down all would be upside down.
        val isOver = (about cross tipped) dot Vec3.Y < 0
        return copy(turn = Turn(if (isOver) facing else tipped, about))
    }

    /** What is in the middle follows the pointer. */
    fun moved(by: Offset): SolidEye = copy(middle = middle - turn.right * (by.x * distance / lens) + turn.up * (by.y * distance / lens))

    /** Closer by [factor], where what is under [pixel] stays there. */
    fun zoomed(factor: Double, pixel: Offset): SolidEye {
        val new = (distance / factor).coerceIn(CLOSEST, FARTHEST)
        val way = ray(pixel).way
        val under = place + way * (distance / (way dot turn.facing))
        return copy(middle = under + (middle - under) * (new / distance), distance = new)
    }

    fun camera(): Camera {
        val (x, y, z) = Triple(turn.right, turn.up, -turn.facing)
        val near = max(distance / DEPTH, NEAREST)
        val far = distance * DEPTH
        val up = 1 / tan(HALF_ANGLE)
        val across = up * height / width
        val from = place
        fun row(axis: Vec3) = listOf(axis.x, axis.y, axis.z, -(axis dot from))
        val rows = listOf(
            row(x).map { it * across },
            row(y).map { it * up },
            row(z).mapIndexed { i, part -> part * (far + near) / (near - far) + if (i == LAST) 2 * far * near / (near - far) else 0.0 },
            row(z).map { -it },
        )
        return Camera(
            viewProjection = FloatArray(rows.size * rows.size) { rows[it % rows.size][it / rows.size].toFloat() },
            position = from.toFloats(),
            viewDirection = z.toFloats(),
            right = x.toFloats(),
            up = y.toFloats(),
            distance = distance.toFloat(),
        )
    }

    private fun Vec3.toFloats() = floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat())

    companion object {
        private const val HALF_ANGLE = 15 * PI / 180
        private const val PER_PIXEL = 0.008
        private const val CLOSEST = 2.0
        private const val FARTHEST = 10_000.0
        private const val NEAREST = 0.5
        private const val DEPTH = 20
        private const val LAST = 3

        /** From the front left and above, as a board lies on a desk. */
        private val FIRST = Turn.looking(Vec3(0.45, -0.75, -0.55).unit, Vec3.Y, -Vec3.Z)

        /** All of a board that is [across] by [along] millimetres, in a view of so many pixels. */
        fun around(across: Double, along: Double, width: Int, height: Int): SolidEye {
            val size = max(across, along).coerceAtLeast(1.0) * FILL
            val narrow = max(1.0, height.toDouble() / width)
            return SolidEye(FIRST, Vec3.Zero, size / 2 / tan(HALF_ANGLE) * narrow, width, height)
        }

        private const val FILL = 1.35
    }
}

/** This turned about [axis], which is one long, by [angle]. */
private fun Vec3.about(axis: Vec3, angle: Double): Vec3 =
    this * cos(angle) + (axis cross this) * sin(angle) + axis * ((axis dot this) * (1 - cos(angle)))
