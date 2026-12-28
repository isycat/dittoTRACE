package dittotrace.painting

import dittotrace.geometry.Box
import dittotrace.geometry.Point
import kotlin.math.roundToInt

/**
 * Where a board or a sheet is looked at from: [x] and [y] in millimetres are in the middle of the view, and a pixel shows [scale]
 * millimetres. There are [units] of what is shown in a millimetre. From the back a board is seen as when it is turned over, left for
 * right.
 */
data class FlatEye(val x: Double, val y: Double, val scale: Double, val isFromBack: Boolean = false, val units: Double = BOARD_UNITS) {
    private val across get() = if (isFromBack) -scale else scale

    /** Where the pixel is that lies [right] and [down] from the middle of the view. */
    fun pointAt(right: Double, down: Double): Point = Point(((x + right * across) * units).toInt(), ((y + down * scale) * units).toInt())

    /** How many pixels right and down from the middle of the view [point] is. */
    fun placeOf(point: Point): Pair<Double, Double> = Pair((point.x / units - x) / across, (point.y / units - y) / scale)

    /** What is under the pointer stays there when all is dragged by so many pixels. */
    fun dragged(right: Double, down: Double): FlatEye = copy(x = x - right * across, y = y - down * scale)

    /** Closer by [factor], or farther below 1, around the pixel that lies [right] and [down] from the middle of the view. */
    fun zoomed(factor: Double, right: Double, down: Double): FlatEye {
        val closer = copy(scale = (scale / factor).coerceIn(CLOSEST, FARTHEST))
        return closer.copy(x = x + right * (across - closer.across), y = y + down * (scale - closer.scale))
    }

    /** How large all is shown, in hundredths of its true size on a screen with 96 pixels in an inch. */
    val percent: Int get() = (TRUE_SIZE / scale).roundToInt()

    fun turnedOver(): FlatEye = copy(isFromBack = !isFromBack)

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
        /** What a pixel shows at true size, in hundredths of a millimetre. */
        private const val TRUE_SIZE = 25.4 / 96 * 100

        /** The units of boards in a millimetre. */
        const val BOARD_UNITS = 1_000_000.0

        /** The units of schematics in a millimetre. */
        const val SHEET_UNITS = 10_000.0

        private const val CLOSEST = 0.0001
        private const val FARTHEST = 10.0

        /** The share of the view that is filled when all is shown. */
        private const val FILLED = 0.86

        /** All of [box] in a view of [width] times [height] pixels. */
        fun around(box: Box, width: Int, height: Int, isFromBack: Boolean = false, units: Double = BOARD_UNITS): FlatEye {
            if (box.width <= 0 && box.height <= 0) return FlatEye(0.0, 0.0, FARTHEST / width.coerceAtLeast(1), isFromBack, units)
            val scale = maxOf(box.width / units / width, box.height / units / height) / FILLED
            val middle = box.center
            return FlatEye(middle.x / units, middle.y / units, scale.coerceIn(CLOSEST, FARTHEST), isFromBack, units)
        }
    }
}
