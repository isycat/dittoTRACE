package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons
import dittotrace.geometry.Point
import kotlin.math.abs

/** What the places say that are pressed for something new on a sheet. */
internal enum class PenShape(val most: Int) {
    /** Where it is. */
    SPOT(1),

    /** Two corners of it. */
    BOX(2),

    /** Where it begins, turns and ends, in any direction. */
    LINE(Int.MAX_VALUE),

    /** Where it begins, turns and ends, level or upright all the way. */
    WIRE(Int.MAX_VALUE),
}

/** Something new that a tool puts on a sheet, as menus and tools call it. */
internal enum class SheetKind(val title: String, private val symbol: () -> ImageVector, val shape: PenShape = PenShape.SPOT) {
    PART("Add a part", { SheetIcons.Part }),
    WIRE("Wire", { SheetIcons.Wire }, PenShape.WIRE),
    BUS("Bus", { TraceIcons.Net }, PenShape.WIRE),
    NAME("Name a wire", { SheetIcons.Name }),
    NAME_EVERYWHERE("Name on all sheets", { SheetIcons.Name }),
    NAME_ABOVE("Name for the sheet above", { SheetIcons.Name }),
    POWER("Add power", { SheetIcons.Power }),
    SHEET("Sheet", { DittoIcons.AccountTree }, PenShape.BOX),
    SHEET_PIN("Pin on a sheet", { SheetIcons.SheetPin }),
    NOT_CONNECTED("Mark as not connected", { DittoIcons.Close }),
    DRAWING("Draw", { ToolIcons.Draw }, PenShape.LINE),
    RECTANGLE("Rectangle", { ToolIcons.Rectangle }, PenShape.BOX),
    CIRCLE("Circle", { ToolIcons.Circle }, PenShape.BOX),
    TEXT("Text", { ToolIcons.Text }),
    TEXT_BOX("Text box", { ToolIcons.Text }, PenShape.BOX),
    TABLE("Table", { ToolIcons.Table }),
    ;

    val icon: ImageVector get() = symbol()
}

/** Takes the places where something new of [kind] goes on a sheet. It stays in the hand for the next one. */
internal class SheetPen(val kind: SheetKind) {
    /** The corners so far. */
    var points: List<Point> by mutableStateOf(emptyList())
        private set

    /** Where the pointer is, or null before it is over the sheet. */
    var pointer: Point? by mutableStateOf(null)
        private set

    /** Whether the next part of a wire leaves its last corner level, which the first move away from there says. */
    private var startsLevel: Boolean? = null

    /** The corners with those on the way to the pointer. */
    val way: List<Point> get() = points + pointer?.let(::wayTo).orEmpty()

    fun move(to: Point) {
        pointer = to
        val last = points.lastOrNull() ?: return
        val way = to - last
        if (way == Point.ZERO) {
            startsLevel = null
        } else if (startsLevel == null) {
            startsLevel = abs(way.x) >= abs(way.y)
        }
    }

    /** Hears a press at [at], which [ends] a wire where something is that it can join. Gives all places where this was the last one. */
    fun press(at: Point, ends: Boolean): List<Point>? {
        move(at)
        if (at == points.lastOrNull()) return finish()
        val isFirst = points.isEmpty()
        points = points + wayTo(at)
        startsLevel = null
        val isDone = points.size >= kind.shape.most || (kind.shape == PenShape.WIRE && ends && !isFirst)
        return if (isDone) taken() else null
    }

    /** The places so far, where they are enough. The pen then starts anew. */
    fun finish(): List<Point>? = if (points.size > 1) taken() else null

    /** Lets go of the places so far. Whether there were any. */
    fun drop(): Boolean = points.isNotEmpty().also { points = emptyList() }

    private fun taken() = points.also { points = emptyList() }

    private fun wayTo(to: Point): List<Point> {
        val last = points.lastOrNull()?.takeIf { kind.shape == PenShape.WIRE }
        if (last == null || last.x == to.x || last.y == to.y) return listOf(to)
        return listOf(if (startsLevel != false) Point(to.x, last.y) else Point(last.x, to.y), to)
    }
}
