package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons
import dittotrace.geometry.Point

/** Something new that a tool puts on a board, as menus and tools call it. */
internal enum class PutKind(val title: String, private val symbol: () -> ImageVector, val sketch: SketchKind? = null) {
    VIA("Through via", { ToolIcons.Via }),
    LASER_VIA("Laser via", { ToolIcons.Laser }),
    VIA_STACK("Stack of vias", { ToolIcons.Stack }),
    STITCHES("Stitch an area", { ToolIcons.Stitch }, SketchKind.AREA),
    COPPER("Copper area", { ToolIcons.Area }, SketchKind.AREA),
    KEEP_OUT("Keep-out area", { DittoIcons.Block }, SketchKind.AREA),
    DIMENSION("Dimension", { ToolIcons.Dimension }, SketchKind.DIMENSION),
    DRAWING("Lines", { ToolIcons.Draw }, SketchKind.LINE),
    RECTANGLE("Rectangle", { ToolIcons.Rectangle }, SketchKind.RECTANGLE),
    MIDDLE_RECTANGLE("Centre rectangle", { ToolIcons.MiddleRectangle }, SketchKind.MIDDLE_RECTANGLE),
    CIRCLE("Circle", { ToolIcons.Circle }, SketchKind.CIRCLE),
    ARC("Arc", { DittoIcons.Curve }, SketchKind.ARC),
    ARC_THROUGH("Arc from 3 points", { DittoIcons.Curve }, SketchKind.ARC_THROUGH),
    TANGENT_ARC("Tangent arc", { DittoIcons.Curve }, SketchKind.TANGENT_ARC),
    SLOT("Slot", { ToolIcons.Slot }, SketchKind.SLOT),
    TRIM("Trim", { ToolIcons.Trim }, SketchKind.TRIM),
    FILLET("Fillet", { SketchToolIcons.Fillet }, SketchKind.FILLET),
    CHAMFER("Chamfer", { SketchToolIcons.Chamfer }, SketchKind.CHAMFER),
    OFFSET("Offset", { SketchToolIcons.Offset }, SketchKind.OFFSET),
    TEXT("Text", { ToolIcons.Text }),
    BARCODE("Barcode", { ToolIcons.Barcode }),
    HOLE("Hole", { ToolIcons.Hole }),
    HOLE_TABLE("Drill table", { ToolIcons.Table }),
    LAYER_TABLE("Layer table", { ToolIcons.Table }),
    ;

    val icon: ImageVector get() = symbol()

    companion object {
        /** What the tool Draw is held for. */
        val DRAWN = listOf(DRAWING, RECTANGLE, MIDDLE_RECTANGLE, CIRCLE, ARC, ARC_THROUGH, TANGENT_ARC, SLOT)

        /** What changes a sketch that is open. */
        val RESHAPING = listOf(TRIM, FILLET, CHAMFER, OFFSET)
    }
}

/** Takes the place where something new of [kind] goes, unless that is sketched. It stays in the hand for the next one. */
internal class PutTool(val kind: PutKind) {
    /** Where the pointer is, or null before it is over the board. */
    var pointer: Point? by mutableStateOf(null)
        private set

    fun move(to: Point) {
        pointer = to
    }
}
