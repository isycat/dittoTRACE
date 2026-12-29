package dittotrace.app

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo
import kotlin.test.Test
import kotlin.test.assertEquals

class HalvesTest {
    /** A white line of one pixel at [at], level or upright, on black. */
    private fun line(at: Int, isLevel: Boolean) = Bitmap().apply {
        allocPixels(ImageInfo.makeN32(SIZE, SIZE, ColorAlphaType.OPAQUE))
        installPixels(
            ByteArray(SIZE * SIZE * 4) {
                val pixel = it / 4
                if (it % 4 == 3 || (if (isLevel) pixel / SIZE else pixel % SIZE) == at) -1 else 0
            },
        )
    }

    @Test
    fun aThinLineIsAsBrightWhereverItLies() {
        for (isLevel in listOf(true, false)) {
            for (at in 8 until 12) {
                val half = line(at, isLevel).shrunk(4)
                assertEquals(SIZE / 2, half.width)
                val light = (0 until SIZE / 2).sumOf { Color.getR(if (isLevel) half.getColor(5, it) else half.getColor(it, 5)) }
                assertEquals(127.5, light.toDouble(), 1.0, "at $at, level: $isLevel")
            }
        }
    }

    private companion object {
        const val SIZE = 32
    }
}
