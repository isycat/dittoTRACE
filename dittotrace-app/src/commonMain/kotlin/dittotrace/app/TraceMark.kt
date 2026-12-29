package dittotrace.app

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Text

/** The mark of dittoTRACE: a block with a track between two pads on its top. */
internal object TraceMark : Painter() {
    private const val SIDE = 64f
    private const val TRACK = 3.6f
    private val pad = Size(9.2f, 5.4f)
    private val light = Color(0xFFF1EAFF)

    // Read as it is first drawn, since a program names its mark before it can make paths.
    private val sides by lazy {
        listOf(
            "M6 22L32 8L58 22L32 36Z" to Color(0xFFB58CFF),
            "M6 22L32 36V58L6 44Z" to Color(0xFF7A4DF0),
            "M58 22L32 36V58L58 44Z" to Color(0xFF9A70FF),
        ).map { (path, colour) -> read(path) to colour }
    }
    private val track by lazy { read("M19 22L29 16.6L39 22L46 18.2") }
    private val pads = listOf(Offset(19f, 22f), Offset(46f, 18.4f))

    override val intrinsicSize: Size get() = Size(SIDE, SIDE)

    override fun DrawScope.onDraw() = scale(size.width / SIDE, size.height / SIDE, Offset.Zero) {
        for ((path, colour) in sides) drawPath(path, colour)
        drawPath(track, light, style = Stroke(TRACK, cap = StrokeCap.Round, join = StrokeJoin.Round))
        for (middle in pads) drawOval(light, middle - Offset(pad.width / 2, pad.height / 2), pad)
    }

    private fun read(path: String): Path = PathParser().parsePathString(path).toPath()
}

/** The name as it is written large. */
@Composable
internal fun TraceName() = Row(Modifier.semantics(mergeDescendants = true) { heading() }) {
    val style = Ditto.type.headline.copy(fontSize = 22.sp, lineHeight = 28.sp)
    Text("ditto", style = style.copy(fontWeight = FontWeight.Normal), color = Ditto.colors.onSurface)
    Text("TRACE", style = style.copy(fontWeight = FontWeight.Bold), color = Ditto.colors.primary)
}
