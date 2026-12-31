package dittotrace.app

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Text

/**
 * The logo of dittoTRACE, drawn as dittotrace-desktop/icons/dittotrace.svg has it: four tracks that end in vias. On a [tile] it is the icon
 * of the window. third-party/third-party.txt says whose work it is based on.
 */
internal class TraceMark(private val tile: Boolean = false) : Painter() {
    // Made as it is first drawn, since a program names its mark before it can make paths.
    private val tracks by lazy {
        listOf(
            Track("M170 390L410 390L542 258", Offset(170f, 390f), Offset(580f, 220f), Color(0xFF9268F8), Color(0xFFA881FB)),
            Track("M170 485L520 485L591 414L724 414", Offset(170f, 485f), Offset(780f, 414f), Color(0xFFA47CFB), Color(0xFFBC98FC)),
            Track("M170 580L574 580", Offset(170f, 580f), Offset(630f, 580f), Color(0xFF8959F5), Color(0xFFA179FB)),
            Track("M170 675L320 675L465 820L524 820", Offset(170f, 675f), Offset(580f, 820f), Color(0xFF9A70FA), Color(0xFFB28BFC)),
        )
    }

    override val intrinsicSize: Size get() = Size(SIDE, SIDE)

    override fun DrawScope.onDraw() = scale(size.width / SIDE, size.height / SIDE, Offset.Zero) {
        if (tile) drawTile()
        translate(RIGHT, DOWN) {
            // The light falls on the tracks alone, and once where a track and its via lie over each other.
            drawContext.canvas.saveLayer(all, Paint())
            for (track in tracks) {
                drawPath(track.path, track.colour, style = line)
                drawCircle(track.colour, RADIUS, track.via, style = line)
            }
            drawRect(light, all.topLeft, all.size, blendMode = BlendMode.SrcAtop)
            drawContext.canvas.restore()
        }
    }

    private fun DrawScope.drawTile() {
        val at = Offset(BORDER / 2, BORDER / 2)
        val inner = Size(SIDE - BORDER, SIDE - BORDER)
        drawRoundRect(ground, at, inner, CornerRadius(ROUND))
        drawRoundRect(edge, at, inner, CornerRadius(ROUND), style = Stroke(BORDER))
    }

    private class Track(way: String, start: Offset, val via: Offset, from: Color, to: Color) {
        val path = PathParser().parsePathString(way).toPath()
        val colour = Brush.linearGradient(listOf(from, to), start, via)
    }

    private companion object {
        const val SIDE = 1024f
        const val BORDER = 32.768f
        const val ROUND = 225.28f
        const val RIGHT = 12f
        const val DOWN = -8f
        const val RADIUS = 50f
        val all = Rect(0f, 0f, SIDE, SIDE)
        val line = Stroke(54f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val ground = Color(0xFF1D1C28)
        val edge = Color(0xFF363545)
        val shine = Color(0xFFDCC9FF)
        val light = Brush.linearGradient(listOf(shine.copy(alpha = 0.6f), shine.copy(alpha = 0f)), Offset(828f, 372f), Offset(573f, 627f))
    }
}

/** The name as it is written large. */
@Composable
internal fun TraceName() = Row(Modifier.semantics(mergeDescendants = true) { heading() }) {
    val style = Ditto.type.headline.copy(fontSize = 22.sp, lineHeight = 28.sp)
    Text("ditto", style = style.copy(fontWeight = FontWeight.Normal), color = Ditto.colors.onSurface)
    Text("TRACE", style = style.copy(fontWeight = FontWeight.Bold), color = Ditto.colors.primary)
}
