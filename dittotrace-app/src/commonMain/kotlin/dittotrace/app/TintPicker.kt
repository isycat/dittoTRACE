package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.isycat.compose.ditto.ColourPicker
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.LocalLayers
import com.isycat.compose.ditto.Popover
import com.isycat.compose.ditto.Text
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

/** The colour of [layer] with its letter. A press opens its colour. */
@Composable
internal fun TintButton(layer: Layer, colour: Color, isOpen: Boolean, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(5.dp)
    val ring = if (isOpen) Modifier.border(2.dp, Ditto.colors.onSurface, RoundedCornerShape(8.dp)) else Modifier
    Box(ring.padding(3.dp)) {
        Box(
            Modifier.size(26.dp, 18.dp).background(colour, shape).clickable(role = Role.Button, onClick = onOpen).semantics {
                contentDescription = "Change the colour of ${nameOf(layer)}"
            },
            Alignment.Center,
        ) {
            Text(letterOf(layer), style = Ditto.type.small.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = inkOn(colour))
        }
    }
}

/** The colour of [layer] to change, beside where it is called. What is chosen shows at once and is kept when it closes. */
@Composable
internal fun TintPicker(layer: Layer, tints: LayerTints, onClose: () -> Unit) {
    val layers = LocalLayers.current
    DisposableEffect(layer) { onDispose(tints::keep) }
    Popup(
        remember { BesideIt },
        onClose,
        PopupProperties(focusable = true, clippingEnabled = false),
        onPreviewKeyEvent = layers.keysThere(),
    ) {
        layers.frame {
            Popover {
                Row(Modifier.width(PICKER), verticalAlignment = Alignment.CenterVertically) {
                    Text(nameOf(layer), Modifier.weight(1f), Ditto.type.label)
                    IconButton(DittoIcons.Close, "Close", onClose)
                }
                ColourPicker(
                    colourOf(tints.colours[layer]),
                    { tints.show(layer, it.toArgb() and OPAQUE.inv()) },
                    swatches = EVERY_COPPER.map { colourOf(LayerColours.standard(it)) },
                )
            }
        }
    }
}

/** At the right of what it is opened from, or at its left where there is no room, and all of it in the window. */
private object BesideIt : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val right = anchorBounds.right + AWAY
        val left = anchorBounds.left - AWAY - popupContentSize.width
        val x = if (right + popupContentSize.width <= windowSize.width || left < 0) right else left
        return IntOffset(x, anchorBounds.top.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }

    private const val AWAY = 12
}

private val PICKER = 216.dp
private val DARK_INK = Color(0xFF111118)
private const val READS_DARK = 0.19f
