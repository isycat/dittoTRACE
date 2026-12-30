package dittotrace.app

import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine

/** What a right press in the open sketch of [sketcher] opens, as in dittoCAD: it is about what is picked, picks nothing itself and stops no tool. */
internal fun sketchMenu(sketcher: Sketcher, deleteKey: String): List<MenuEntry> {
    val open = sketcher.open
    if (open.picks.all.none { it is SketchPick.Curve || it is SketchPick.End || it is SketchPick.Tie }) return emptyList()
    val copying = if (open.copying.mirror ==
        null
    ) {
        emptyList()
    } else {
        listOf(MenuItem("Mirror", SketchToolIcons.Mirror) { open.copying.mirror() }, MenuLine)
    }
    return copying + MenuItem("Delete", DittoIcons.Delete, deleteKey, deletes = true) { open.delete() }
}
