package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.model.Layer
import dittotrace.painting.LayerColours
import dittotrace.painting.Rgb
import toolkit.files.Preferences

/** The colours that the person chose for layers, in all designs. They are kept in [store] on this computer, or nowhere where that is null. */
internal class LayerTints(private val store: Preferences? = null) {
    var colours: LayerColours by mutableStateOf(read(store?.read(FILE).orEmpty()))
        private set

    /** Shows [layer] in [colour] while that is being chosen, or in its first one where that is null. */
    fun show(layer: Layer, colour: Rgb?) {
        colours = colours.with(layer, colour)
    }

    /** Keeps the colours as they are shown. */
    fun keep() {
        store?.write(FILE, written(colours))
    }

    fun reset() {
        colours = LayerColours()
        keep()
    }

    companion object {
        private const val FILE = "dittotrace-layer-colours"
        private const val HEX = 16
        private const val DIGITS = 6

        /** Those of who works on this computer. */
        val OF_COMPUTER: LayerTints by lazy { LayerTints(Preferences.shared()) }

        /** A line for each layer with another colour, as `In5.Cu 347AD4`. */
        fun written(colours: LayerColours): String = colours.chosen.entries.sortedBy { it.key.id }.joinToString("\n") { (layer, colour) ->
            "${layer.fileName} ${inHex(colour)}"
        }

        fun read(text: String): LayerColours = text.lines().fold(LayerColours()) { colours, line ->
            val (name, colour) = line.split(' ').takeIf { it.size == 2 } ?: return@fold colours
            val layer = EVERY_COPPER.find { it.fileName == name } ?: return@fold colours
            colours.with(layer, colour.takeIf { it.length == DIGITS }?.toIntOrNull(HEX))
        }

        /** As `347AD4`. */
        fun inHex(colour: Rgb): String = colour.toString(HEX).uppercase().padStart(DIGITS, '0')
    }
}
