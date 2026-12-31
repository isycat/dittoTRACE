package dittotrace.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.snapping.SnapTargets
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.painting.Showing
import dittotrace.snapping.EvenGrid
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext

/** How the board is looked at, which is no part of the design and not undone. */
internal class BoardSight(val tints: LayerTints = LayerTints()) : FlatSight() {
    private var shown: Showing by mutableStateOf(Showing())

    /** What of the board is shown, in the colours that the person chose for its layers. */
    val showing: Showing by derivedStateOf { shown.copy(colours = tints.colours) }

    /** Which of the lines still to route are drawn. */
    var links: LinksShown by mutableStateOf(LinksShown.ALL)

    /** Whether lines of nets for ground and power are drawn too, and whether lines have the colour that their net group has. */
    var hasPowerLinks: Boolean by mutableStateOf(true)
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

    fun show(layers: Collection<Layer>, isShown: Boolean) {
        shown = shown.copy(hidden = if (isShown) shown.hidden - layers.toSet() else shown.hidden + layers)
    }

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
        /** Where the keys of a board act. */
        val BOARD_KEYS = KeyContext("dittotrace.board", "Board")
    }
}

/** Which lines for connections that no copper makes yet are drawn. */
internal enum class LinksShown { ALL, CHOSEN, NONE }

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
