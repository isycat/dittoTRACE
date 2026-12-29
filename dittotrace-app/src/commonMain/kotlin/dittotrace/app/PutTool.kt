package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons
import dittotrace.geometry.Point
import kotlin.math.hypot

/** So many places make an area, or a dimension. */
private const val CORNERS = 3

/** What the places say that are pressed for something new. */
internal enum class PutShape(val least: Int, val most: Int) {
    /** Where it is. */
    SPOT(1, 1),

    /** The corners around it. A press on the first one closes it. */
    AREA(CORNERS, Int.MAX_VALUE),

    /** Where a line begins, turns and ends. */
    LINE(2, Int.MAX_VALUE),

    /** Two places across from each other. */
    BOX(2, 2),

    /** Its two ends, and how far off it stands. */
    SPAN(CORNERS, CORNERS),
}

/** Something new that a tool puts on a board, as menus and tools call it. */
internal enum class PutKind(val title: String, private val symbol: () -> ImageVector, val shape: PutShape = PutShape.SPOT) {
    VIA("Through via", { ToolIcons.Via }),
    LASER_VIA("Laser via", { ToolIcons.Laser }),
    VIA_STACK("Stack of vias", { ToolIcons.Stack }),
    STITCHES("Stitch an area", { ToolIcons.Stitch }, PutShape.AREA),
    COPPER("Copper area", { ToolIcons.Area }, PutShape.AREA),
    KEEP_OUT("Keep-out area", { DittoIcons.Block }, PutShape.AREA),
    DIMENSION("Dimension", { ToolIcons.Dimension }, PutShape.SPAN),
    DRAWING("Lines", { ToolIcons.Draw }, PutShape.LINE),
    RECTANGLE("Rectangle", { ToolIcons.Rectangle }, PutShape.BOX),
    CIRCLE("Circle", { ToolIcons.Circle }, PutShape.BOX),
    TEXT("Text", { ToolIcons.Text }),
    BARCODE("Barcode", { ToolIcons.Barcode }),
    HOLE("Hole", { ToolIcons.Hole }),
    HOLE_TABLE("Drill table", { ToolIcons.Table }),
    LAYER_TABLE("Layer table", { ToolIcons.Table }),
    ;

    val icon: ImageVector get() = symbol()
}

/** Takes the places where something new of [kind] goes. It stays in the hand for the next one. */
internal class PutTool(val kind: PutKind) {
    /** The places that were pressed. */
    var points: List<Point> by mutableStateOf(emptyList())
        private set

    /** Where the pointer is, or null before it is over the board. */
    var pointer: Point? by mutableStateOf(null)
        private set

    /** Whether the places so far are enough. */
    val canFinish: Boolean get() = points.size >= kind.shape.least

    fun move(to: Point) {
        pointer = to
    }

    /** Hears a press at [at], where places up to [reach] away count as the same. Gives all places where this was the last one. */
    fun press(at: Point, reach: Int): List<Point>? {
        pointer = at
        val isAgain = points.lastOrNull()?.isNear(at, reach) == true
        val closes = kind.shape == PutShape.AREA && points.size >= kind.shape.least && points.first().isNear(at, reach)
        if (closes || isAgain) return finish()
        points = points + at
        return if (points.size == kind.shape.most) finish() else null
    }

    /** The places so far, where they are enough. The tool then starts anew. */
    fun finish(): List<Point>? = points.takeIf { canFinish }?.also { points = emptyList() }

    /** Lets go of the places so far. Whether there were any. */
    fun drop(): Boolean = points.isNotEmpty().also { points = emptyList() }

    private fun Point.isNear(other: Point, reach: Int) = hypot((x - other.x).toDouble(), (y - other.y).toDouble()) <= reach
}
