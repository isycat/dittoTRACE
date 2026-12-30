package dittotrace.app

import com.isycat.compose.ditto.MenuItem
import dittotrace.app.DesignDocument.Side
import dittotrace.board.ItemKey
import dittotrace.board.view.FootprintItem
import dittotrace.geometry.Box
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext

/**
 * The key that shows all in the flat view that is in front, as in the other ditto apps, and the entry of menus that does the same.
 * [sight] is that view, or null where there is none, and [chosen] the box around what is chosen, which is empty for nothing.
 */
internal class FrameKey(private val sight: () -> FlatSight?, private val chosen: () -> Box) {
    val action = KeyAction(
        id = "dittotrace.flat.frame",
        title = "Reset view",
        explains = "Shows all of what is selected, or else all there is",
        context = KeyContext("dittotrace.flat", "Flat view"),
        defaults = listOf(KeyChord(KeyCodes.F)),
        enabled = { sight()?.eye != null },
        run = ::frame,
    )

    fun item() = MenuItem(action.title, keys = action.defaults.first().text()) { frame() }

    private fun frame() {
        sight()?.frame(chosen().takeIf { !it.isEmpty })
    }
}

/** The flat view of this design that is in front, or null while that is in space. */
internal val DesignDocument.flatSight: FlatSight?
    get() = when (side) {
        Side.BOARD -> sight
        Side.SCHEMATIC -> sheets.shown?.let { sheets[it.view.path] }
        Side.SOLID -> null
    }

/** The box around what is chosen in the flat view that is in front. A footprint counts without its texts. */
internal fun DesignDocument.chosenBox(): Box = when (side) {
    Side.BOARD -> tools.choice.items.mapNotNull { openBoard?.view?.get(ItemKey(it)) }.map {
        if (it is FootprintItem) it.form.boxWithoutTexts else it.box
    }

    Side.SCHEMATIC -> sheets.shown?.view?.let { view -> sheetTools.choice.items.map(view::box) }.orEmpty()

    Side.SOLID -> emptyList()
}.fold(Box.EMPTY, Box::merged)

/** The box around what is chosen of the side of this part that is in front. */
internal fun PartDocument.chosenBox(): Box = when (side) {
    PartDocument.Side.SYMBOL -> tools.chosen.fold(Box.EMPTY) { all, each -> all.merged(symbol.boxOf(each)) }
    PartDocument.Side.FOOTPRINT -> footprintTools.chosen.let { if (it.isEmpty()) Box.EMPTY else footprint.boxOf(it) }
}
