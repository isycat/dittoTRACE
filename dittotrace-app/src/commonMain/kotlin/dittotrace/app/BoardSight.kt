package dittotrace.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.snapping.SnapTargets
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.painting.BoardType
import dittotrace.painting.Kept
import dittotrace.painting.Showing
import dittotrace.snapping.EvenGrid
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext

/** How the board is looked at, which is no part of the design and not undone. */
internal class BoardSight(val tints: LayerTints = LayerTints(), private val chosen: () -> Kept = { Kept.NOTHING }) : FlatSight() {
    private var shown: Showing by mutableStateOf(Showing())

    /** What of the board is shown, in the colours that the person chose for its layers. */
    val showing: Showing by derivedStateOf {
        val seen = shown.copy(colours = tints.colours)
        // What is worked on is always seen at its full strength.
        seen.copy(
            otherCopper = if (layer == seen.otherSide) FULL else otherCopper,
            kept = if (hidesThings) chosen() + pointed else Kept.NOTHING,
        )
    }

    /** Whether there are things that only their type hides. Courtyards aren't things of their own. */
    val hidesThings: Boolean get() = shown.hiddenTypes.any { it != BoardType.COURTYARDS }

    /** What the row under the pointer in a list stands for, which is drawn also where its type isn't. */
    var pointed: Kept by mutableStateOf(Kept.NOTHING)

    /** How strongly the outer copper is drawn that is not looked at, in hundredths. With 0 it isn't. */
    var otherCopper: Int by mutableIntStateOf(LESS)

    /** How strongly lines still to route are drawn, in hundredths: those of ground and power, and all others. With 0 they aren't. */
    var powerLinks: Int by mutableIntStateOf(LESS)
    var signalLinks: Int by mutableIntStateOf(FULL)

    /** Whether the lines of all nets are drawn, and not only those of what is chosen or being routed. */
    var hasAllLinks: Boolean by mutableStateOf(false)

    /** Whether lines have the colour that their net group has. */
    var hasGroupColours: Boolean by mutableStateOf(true)

    /** Whether the name of its net is written on a track that is wide enough in the view. */
    var hasNetNames: Boolean by mutableStateOf(true)

    /** What things come to when they are carried near it. */
    var snaps: Snaps by mutableStateOf(Snaps())

    fun change(showing: Showing) {
        shown = showing
    }

    val turnOver = KeyAction(
        id = "dittotrace.board.turn-over",
        title = "See from the back",
        explains = "Shows the board from its other side",
        context = BOARD_KEYS,
        defaults = listOf(KeyChord(KeyCodes.B, shift = true)),
        run = { seeOtherSide() },
    )

    /** The layer that is worked on. */
    var layer: Layer by mutableStateOf(Layer.FRONT_COPPER)

    /** Goes on to work on [layer], which is then to be seen. */
    fun workOn(layer: Layer) {
        if (layer != this.layer) show(listOf(layer), isShown = true)
        this.layer = layer
    }

    fun show(layers: Collection<Layer>, isShown: Boolean) {
        shown = shown.copy(hidden = if (isShown) shown.hidden - layers.toSet() else shown.hidden + layers)
    }

    fun show(type: BoardType, isShown: Boolean) {
        shown = shown.with(type, isShown)
    }

    /** Shows what a tool draws that is taken: things of [types] on [layers]. */
    fun showDrawn(types: Collection<BoardType>, layers: Collection<Layer>) {
        types.forEach { show(it, isShown = true) }
        show(layers, isShown = true)
    }

    /** Shows tracks and vias on [layers], as a tool draws them there. */
    fun showTracks(layers: Collection<Layer>) = showDrawn(listOf(BoardType.TRACKS, BoardType.VIAS), layers)

    /** Shows the layers that are there at first, for the side that is looked at. */
    fun showUsual() {
        val first = Showing().let { if (shown.isFromBack) it.turnedOver() else it }
        shown = shown.copy(hidden = first.hidden)
    }

    fun seeOtherSide() {
        eye = eye?.turnedOver()
        shown = shown.turnedOver()
    }

    companion object {
        private const val FULL = 100
        private const val LESS = 40

        /** Where the keys of a board act. */
        val BOARD_KEYS = KeyContext("dittotrace.board", "Board")
    }
}

/** What things come to when they are carried near it. */
internal data class Snaps(
    val grid: Boolean = true,
    val pads: Boolean = true,
    val tracks: Boolean = true,
    val lines: Boolean = true,
    val gaps: Boolean = false,
    /** How far apart the points of the grid are. */
    val pitch: Int = GRIDS[1],
) {
    /** The grid, or null where things don't come to it. */
    val evenGrid: EvenGrid? get() = EvenGrid(Point(pitch, pitch)).takeIf { grid }

    fun targets() = SnapTargets(pads = pads, tracks = tracks, graphics = false, curves = false, contacts = lines, layout = gaps)

    companion object {
        /** The grids to choose from. */
        val GRIDS = listOf(50_000, 100_000, 250_000, 500_000, 1_000_000, 1_270_000, 2_540_000)
    }
}
