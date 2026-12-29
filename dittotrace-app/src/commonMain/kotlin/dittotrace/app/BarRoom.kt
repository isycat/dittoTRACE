package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Where the bars over a view reach its panels: those at the right then begin below the menus, and a column that the tools at the
 * bottom would lie on ends above them.
 */
internal class BarRoom {
    /** How much room is left at the right of the menus. */
    private var left: Dp by mutableStateOf(Dp.Infinity)

    /** How wide the view is. */
    private var wide: Dp by mutableStateOf(Dp.Infinity)

    /** Whether the menus reach to where the panels at the right stand. */
    val isTight: Boolean get() = covers(VIEW_EDGE + PANEL_WIDE)

    /** How far from the top the panels at the right begin. */
    val top: Dp get() = if (isTight) BELOW_BAR else VIEW_EDGE

    /** Whether something at the top that reaches [wide] from the right edge would lie under the menus. */
    fun covers(wide: Dp): Boolean = left < wide

    /** How far from the bottom a [column] at one side of the view ends: clear of the status text, and of the tools where they reach it. */
    fun below(column: Dp = PANEL_WIDE): Dp {
        val isFree = (wide - TOOLS_WIDE) / 2 >= column + VIEW_EDGE * 2
        return if (isFree) BELOW_PANELS else TOOLS_HIGH + BELOW_PANELS
    }

    /** For the row with the menus, which stands in a view that is [wide]. */
    @Composable
    fun watched(wide: Dp): Modifier {
        val density = LocalDensity.current
        return Modifier.onGloballyPositioned { bar ->
            this.wide = wide
            left = wide - with(density) { bar.boundsInParent().right.toDp() }
        }
    }

    private companion object {
        /** As wide as shared panels are. */
        val PANEL_WIDE = 288.dp
        val BELOW_BAR = 64.dp
    }
}
