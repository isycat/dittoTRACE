package dittotrace.app

import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem

/** What a right press in the sketch [open] opens, as in dittoCAD: it is about what is picked, picks nothing itself and stops no tool. */
internal fun sketchMenu(open: OpenSketch, deleteKey: String): List<MenuEntry> =
    if (open.picks.all.none { it is SketchPick.Curve || it is SketchPick.End || it is SketchPick.Tie }) {
        emptyList()
    } else {
        listOf(MenuItem("Delete", DittoIcons.Delete, deleteKey, deletes = true) { open.delete() })
    }
