package dittotrace.app

import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine

/**
 * What a right press in the open sketch of [sketcher] opens, as in dittoCAD: it is about what is picked, picks nothing itself and stops no
 * tool. With nothing picked it offers the tool that offsets, which it can [take].
 */
internal fun sketchMenu(sketcher: Sketcher, deleteKey: String, take: (SketchKind?) -> Unit): List<MenuEntry> {
    val open = sketcher.open
    val copying = open.copying
    val offset = MenuItem("Offset", SketchToolIcons.Offset) { sketcher.offset(take) }
    if (open.picks.all.none { it is SketchPick.Curve || it is SketchPick.End || it is SketchPick.Tie }) return listOf(offset)
    val copies = listOfNotNull(
        offset.takeIf { open.offsetPicked.isNotEmpty() },
        MenuItem("Flip the offset's side", SketchToolIcons.Flip) { copying.flipOffset() }.takeIf { copying.flippable != null },
        MenuItem("Mirror", SketchToolIcons.Mirror) { copying.mirror() }.takeIf { copying.mirror != null },
    )
    val delete = MenuItem("Delete", DittoIcons.Delete, deleteKey, deletes = true) { open.delete() }
    return if (copies.isEmpty()) listOf(delete) else copies + MenuLine + delete
}
