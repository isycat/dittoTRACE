package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.model.Layer
import dittotrace.painting.BoardEye
import dittotrace.painting.Showing
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext

/** How the board is looked at, which is no part of the design and not undone. */
internal class BoardSight {
    /** Null until the view has a size to show the whole board in. */
    var eye: BoardEye? by mutableStateOf(null)
    var showing: Showing by mutableStateOf(Showing())
        private set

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
        showing = showing.copy(hidden = if (isShown) showing.hidden - layers.toSet() else showing.hidden + layers)
    }

    fun seeOtherSide() {
        eye = eye?.turnedOver()
        showing = showing.turnedOver()
    }

    companion object {
        /** Where the keys of a board act. */
        val BOARD_KEYS = KeyContext("dittotrace.board", "Board")
    }
}
