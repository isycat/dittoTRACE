package dittotrace.painting

import dittotrace.geometry.Box
import dittotrace.geometry.Point

/**
 * Where a board is looked at from: [x] and [y] in millimetres are in the middle of the view, and a pixel shows [scale] millimetres.
 * From the back the board is seen as when it is turned over, left for right.
 */
data class BoardEye(val x: Double, val y: Double, val scale: Double, val isFromBack: Boolean = false) {
    private val across get() = if (isFromBack) -scale else scale

    /** Where on the board the pixel is that lies [right] and [down] from the middle of the view. */
    fun pointAt(right: Double, down: Double): Point = Point(((x + right * across) * UNITS).toInt(), ((y + down * scale) * UNITS).toInt())

    /** What is under the pointer stays there when the board is dragged by so many pixels. */
    fun dragged(right: Double, down: Double): BoardEye = copy(x = x - right * across, y = y - down * scale)

    /** Closer by [factor], or farther below 1, around the pixel that lies [right] and [down] from the middle of the view. */
    fun zoomed(factor: Double, right: Double, down: Double): BoardEye {
        val closer = copy(scale = (scale / factor).coerceIn(CLOSEST, FARTHEST))
        return closer.copy(x = x + right * (across - closer.across), y = y + down * (scale - closer.scale))
    }

    fun turnedOver(): BoardEye = copy(isFromBack = !isFromBack)

    /** The way from millimetres off ([fromX], [fromY]) to clip space, column by column, for a view of [width] times [height] pixels. */
    fun projection(width: Int, height: Int, fromX: Double, fromY: Double): FloatArray {
        val perX = 2 / (width * across)
        val perY = -2 / (height * scale)
        return floatArrayOf(
            perX.toFloat(), 0f, 0f, 0f,
            0f, perY.toFloat(), 0f, 0f,
            0f, 0f, 1f, 0f,
            ((fromX - x) * perX).toFloat(), ((fromY - y) * perY).toFloat(), 0f, 1f,
        )
    }

    companion object {
        /** The board's units in a millimetre. */
        const val UNITS = 1_000_000.0

        private const val CLOSEST = 0.0001
        private const val FARTHEST = 10.0

        /** The share of the view that a board fills when all of it is shown. */
        private const val FILLED = 0.86

        /** All of [box] in a view of [width] times [height] pixels. */
        fun around(box: Box, width: Int, height: Int, isFromBack: Boolean = false): BoardEye {
            if (box.width <= 0 && box.height <= 0) return BoardEye(0.0, 0.0, FARTHEST / width.coerceAtLeast(1), isFromBack)
            val scale = maxOf(box.width / UNITS / width, box.height / UNITS / height) / FILLED
            val middle = box.center
            return BoardEye(middle.x / UNITS, middle.y / UNITS, scale.coerceIn(CLOSEST, FARTHEST), isFromBack)
        }
    }
}
