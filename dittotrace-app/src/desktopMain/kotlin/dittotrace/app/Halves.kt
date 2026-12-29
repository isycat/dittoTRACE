package dittotrace.app

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use

/**
 * This at half its size, where each pixel is the middle of four, and this one freed. What is shown at less than half its size at once
 * leaves out pixels, and with them lines that are thin.
 */
internal fun Bitmap.halved(): Bitmap = use { whole ->
    Bitmap().also { half ->
        half.allocPixels(ImageInfo.makeN32(whole.width / 2, whole.height / 2, whole.alphaType))
        Canvas(half).use { canvas ->
            Image.makeFromBitmap(whole).use { image ->
                val all = Rect.makeWH(whole.width.toFloat(), whole.height.toFloat())
                canvas.drawImageRect(image, all, Rect.makeWH(half.width.toFloat(), half.height.toFloat()), SamplingMode.LINEAR, null, true)
            }
        }
    }
}

/** This as often [halved] as a picture drawn [finer] than it is shown needs to lose no line on the way to the screen. */
internal fun Bitmap.shrunk(finer: Int): Bitmap = if (finer <= 2) this else halved().shrunk(finer / 2)
