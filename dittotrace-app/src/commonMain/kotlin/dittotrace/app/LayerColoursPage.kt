package dittotrace.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isycat.compose.ditto.ColourField
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Paint
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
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
    val swatches = remember { EVERY_COPPER.map { colourOf(LayerColours.standard(it)) } }
    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        for (column in EVERY_COPPER.chunked(EVERY_COPPER.size / 2)) {
            PropertyRows(Modifier.weight(1f)) {
                for (layer in column) ColourRow(layer, tints, swatches)
            }
        }
    }
    Tracks(tints.colours)
}

@Composable
private fun ColourRow(layer: Layer, tints: LayerTints, swatches: List<Color>) = PropertyRow(
    nameOf(layer),
    changed = "#${LayerTints.inHex(LayerColours.standard(layer))}".takeIf { layer in tints.colours.chosen },
    onBack = {
        tints.show(layer, null)
        tints.keep()
    },
    onPage = true,
) {
    ColourField(
        Paint.Solid(colourOf(tints.colours[layer])),
        {
            tints.show(layer, rgbOf(it))
            tints.keep()
        },
        "Colour of ${nameOf(layer)}",
        Modifier.weight(1f),
        onLive = { tints.show(layer, rgbOf(it)) },
        swatches = swatches,
    )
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
