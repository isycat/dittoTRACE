package dittotrace.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Text
import dittotrace.model.Layer
import dittotrace.painting.LayerColours
import toolkit.appshell.PreferencesPage

/** The page of the preferences with the colour of every copper layer. */
internal fun layerColoursPage(tints: LayerTints): PreferencesPage = PreferencesPage.of(
    "Layer colours",
    TraceIcons.Layers,
    "The colour of each copper layer",
) {
    val isChanged = tints.colours.chosen.isNotEmpty()
    listOf(
        SettingsSection(
            "",
            listOf(
                Setting(
                    "Layer colours",
                    others = EVERY_COPPER.map(::nameOf),
                    default = "the first colours".takeIf { isChanged },
                    onDefault = tints::reset,
                    row = { ColourRows(tints) },
                ),
            ),
        ),
    )
}

/** All layers in two columns, and under them a track in each colour. */
@Composable
private fun ColourRows(tints: LayerTints) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp)) {
    var open by remember { mutableStateOf<Layer?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (column in EVERY_COPPER.chunked(EVERY_COPPER.size / 2)) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)), Arrangement.spacedBy(2.dp)) {
                for (layer in column) {
                    ColourRow(layer, tints, open == layer) { open = if (it) layer else null }
                }
            }
        }
    }
    Tracks(tints.colours)
}

@Composable
private fun ColourRow(layer: Layer, tints: LayerTints, isOpen: Boolean, onOpen: (Boolean) -> Unit) = Box(
    Modifier.fillMaxWidth().height(40.dp).background(Ditto.colors.surfaceContainer),
    Alignment.CenterStart,
) {
    val isChanged = layer in tints.colours.chosen
    val line = RoundedCornerShape(topEnd = 1.dp, bottomEnd = 1.dp)
    if (isChanged) Box(Modifier.size(2.dp, 16.dp).background(Ditto.colors.changed, line))
    Row(Modifier.padding(start = 9.dp, end = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Box {
            TintButton(layer, colourOf(tints.colours[layer]), isOpen) { onOpen(true) }
            if (isOpen) TintPicker(layer, tints) { onOpen(false) }
        }
        ColourName(layer, tints, isChanged)
    }
}

@Composable
private fun RowScope.ColourName(layer: Layer, tints: LayerTints, isChanged: Boolean) {
    Text(nameOf(layer), Modifier.weight(1f))
    Text("#${LayerTints.inHex(tints.colours[layer])}", style = Ditto.type.small, color = Ditto.colors.onSurfaceVariant)
    if (isChanged) {
        IconButton(DittoIcons.Undo, "Back to its first colour", {
            tints.show(layer, null)
            tints.keep()
        })
    }
}

/** A track in each colour beside the others, with its letter, on the ground of a board. */
@Composable
private fun Tracks(colours: LayerColours) = Box(
    Modifier.fillMaxWidth().height(109.dp).clip(RoundedCornerShape(12.dp)).background(VIEW.surface).semantics {
        contentDescription = "A track in each of the ${EVERY_COPPER.size} colours"
    },
) {
    Canvas(Modifier.matchParentSize()) {
        EVERY_COPPER.forEachIndexed { index, layer ->
            val x = (TRACK_FIRST + index * TRACK_STEP).dp.toPx()
            val bend = (TRACK_BEND + index % TRACK_BENDS * TRACK_LOWER).dp.toPx()
            val aside = TRACK_ASIDE.dp.toPx()
            val path = Path().apply {
                moveTo(x, 0f)
                lineTo(x, bend)
                lineTo(x + aside, bend + aside)
                lineTo(x + aside, size.height)
            }
            drawPath(path, colourOf(colours[layer]), style = Stroke(TRACK_WIDE.dp.toPx(), join = StrokeJoin.Round))
        }
    }
    EVERY_COPPER.forEachIndexed { index, layer ->
        Box(Modifier.offset((TRACK_FIRST + index * TRACK_STEP).dp - LETTER / 2, 6.dp).size(LETTER), Alignment.Center) {
            val small = Ditto.type.small.copy(fontSize = LETTER_SIZE)
            Text(letterOf(layer), style = small, color = inkOn(colourOf(colours[layer])))
        }
    }
}

private val LETTER = 16.dp
private val LETTER_SIZE = 6.sp

// The tracks of the picture, in dp: where the first is, how far they are apart, and where each bends aside.
private const val TRACK_FIRST = 14f
private const val TRACK_STEP = 19.2f
private const val TRACK_WIDE = 7f
private const val TRACK_BEND = 25.6f
private const val TRACK_BENDS = 8
private const val TRACK_LOWER = 4.5f
private const val TRACK_ASIDE = 14f
