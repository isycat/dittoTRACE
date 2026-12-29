package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ColourPicker
import com.isycat.compose.ditto.Popover
import com.isycat.compose.ditto.Side
import dittotrace.model.Layer
import dittotrace.painting.LayerColours
import dittotrace.painting.Rgb
import dittotrace.painting.copperLayers

/** All copper layers that a board can have, the front one first. */
internal val EVERY_COPPER: List<Layer> = copperLayers(MOST_COPPER)
private const val MOST_COPPER = 32

/** What stands on the colour of a copper layer: `F`, `B`, or the number of an inner one. */
internal fun letterOf(layer: Layer): String = when (layer) {
    Layer.FRONT_COPPER -> "F"
    Layer.BACK_COPPER -> "B"
    else -> "${layer.copperOrdinal}"
}

internal fun colourOf(colour: Rgb): Color = Color(colour or OPAQUE)

/** What can be read on [ground]. */
internal fun inkOn(ground: Color): Color = if (ground.luminance() > READS_DARK) DARK_INK else Color.White

internal fun rgbOf(colour: Color): Rgb = colour.toArgb() and OPAQUE.inv()

/** The colour of [layer] to change, beside the panel whose row it stands in. What is chosen shows at once and is kept when it closes. */
@Composable
internal fun TintPicker(layer: Layer, tints: LayerTints, onClose: () -> Unit) {
    DisposableEffect(layer) { onDispose(tints::keep) }
    Popover(onClose, side = Side.Left, gap = BESIDE, clearOfPanel = true) {
        ColourPicker(
            colourOf(tints.colours[layer]),
            { tints.show(layer, rgbOf(it)) },
            swatches = EVERY_COPPER.map { colourOf(LayerColours.standard(it)) },
        )
    }
}

private val BESIDE = 10.dp
private val DARK_INK = Color(0xFF111118)
private const val READS_DARK = 0.19f
