package dittotrace.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.renderComposeScene
import com.isycat.compose.ditto.DarkColors
import com.isycat.compose.startup.SplashArt
import com.isycat.compose.startup.SplashColors
import com.isycat.compose.startup.SplashLayout
import com.isycat.compose.startup.SplashWord
import dittotrace.app.TraceProgram
import java.awt.Image
import java.awt.Rectangle
import java.awt.image.BaseMultiResolutionImage
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.roundToInt

private const val STATUS = "Preparing the workspace"

/** As round as the corners of a dialog. */
private const val CORNER = 12f

/** The sizes of the interface that the pictures are drawn for, in percent, as the shared launcher takes them. */
private val scales = listOf(100, 125, 150, 175, 200, 225, 250, 300, 350, 400)

/** The sizes that the mark is drawn in. The nearest larger one is made smaller, so that it stays sharp. */
private val markSizes = listOf(85, 170, 340, 680, 1360)

/**
 * Draws the splash of the ditto programs with dittoTRACE's mark and name into the directory named by the first argument, for the single
 * file's launcher, which shows it until the window has drawn. The build runs it.
 */
fun main(args: Array<String>) {
    val directory = File(args.single()).apply { mkdirs() }
    val art = splashArt()
    val mark = BaseMultiResolutionImage(*markSizes.map(::mark).toTypedArray())
    val lines = mutableListOf("card ${art.width} ${art.height}")
    for (percent in scales) {
        val empty = art.picture(mark, percent, 0f)
        val full = art.picture(mark, percent, 1f)
        val pictures = listOf("empty" to empty, "full" to full, "half" to art.picture(mark, percent, 1f / 2))
        val files = pictures.map { (name, picture) ->
            "$percent-$name.png".also { check(ImageIO.write(picture, "png", directory.resolve(it))) { "No PNG writer" } }
        }
        val bar = difference(empty, full)
        lines += "image $percent ${empty.width} ${empty.height} ${bar.x} ${bar.y} ${bar.width} ${bar.height} ${files.joinToString(" ")}"
    }
    directory.resolve("splash.txt").writeText(lines.joinToString("\n", postfix = "\n"))
}

private fun mark(size: Int): BufferedImage {
    val drawn = renderComposeScene(size, size) { Image(TraceProgram.mark, contentDescription = null, Modifier.fillMaxSize()) }
    return ImageIO.read(checkNotNull(drawn.encodeToData()).bytes.inputStream())
}

private fun splashArt(): SplashArt {
    val colors = DarkColors
    return SplashArt(
        name = listOf(SplashWord("ditto", colors.onSurface), SplashWord("TRACE", colors.primary, bold = true)),
        colors = SplashColors(colors.surfaceLow, colors.outlineVariant, colors.surfaceHighest, colors.primary, colors.onSurfaceVariant),
        cornerRadius = CORNER,
        layout = SplashLayout.Titled,
    )
}

private fun SplashArt.picture(mark: Image, percent: Int, progress: Float): BufferedImage {
    val scale = percent / 100.0
    val picture = BufferedImage((width * scale).roundToInt(), (height * scale).roundToInt(), BufferedImage.TYPE_INT_ARGB)
    val graphics = picture.createGraphics()
    try {
        graphics.scale(scale, scale)
        paint(graphics, mark, STATUS, progress)
    } finally {
        graphics.dispose()
    }
    return picture
}

/** Where [a] and [b] differ, which is the bar's place when one has it empty and the other full. */
private fun difference(a: BufferedImage, b: BufferedImage): Rectangle {
    var left = a.width
    var top = a.height
    var right = -1
    var bottom = -1
    for (y in 0 until a.height) {
        for (x in 0 until a.width) {
            if (a.getRGB(x, y) == b.getRGB(x, y)) continue
            left = minOf(left, x)
            top = minOf(top, y)
            right = maxOf(right, x)
            bottom = maxOf(bottom, y)
        }
    }
    return Rectangle(left, top, right - left + 1, bottom - top + 1)
}
