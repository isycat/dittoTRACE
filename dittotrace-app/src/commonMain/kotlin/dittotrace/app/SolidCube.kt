package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.BesidePanels
import com.isycat.compose.ditto.CubeLanding
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.Upright
import com.isycat.compose.ditto.ViewCube
import com.isycat.compose.ditto.ViewCubeSize

/**
 * The cube that shows and turns the way the board of [document] is looked at in space, and the eye, while that view is the large one. A
 * drag carries the cube to another corner or edge, where it is kept. At the bottom right it stands over the eye, which stays there. Both
 * are drawn last, as the cube is carried over all that floats.
 */
@Composable
internal fun CubeAndEye(document: DesignDocument) {
    if (document.side != DesignDocument.Side.SOLID || document.openBoard == null) return
    val spot = document.cubeSpot
    val panels = document.solidPanels
    val density = LocalDensity.current
    var view by remember { mutableStateOf(Rect.Zero) }
    fun beside(place: CubePlace) = document.panelsBefore(place, view, density)
    CubeLanding(spot, Modifier.onGloballyPositioned { view = it.boundsInWindow() }) { document.edges(it, beside(it), beside(it)) }
    val place = spot.place
    val side = place.side
    val isOverEye = place == CubePlace.BottomRight && document.small.size.width == 0.dp
    val margins = if (isOverEye) PaddingValues(end = EDGE, bottom = EYE_EDGE) else document.edges(place, beside(place), 0.dp)
    if (side == null) {
        Box(Modifier.fillMaxSize(), place.alignment) { SolidCube(document, Modifier.padding(margins)) }
    } else {
        BesidePanels(panels, side, low = place.isLow, margins = margins) {
            SolidCube(document, Modifier)
            if (isOverEye) EyeOnView(Modifier) { solidViewMenu(document, document.solidSight) }
        }
    }
    if (!isOverEye) EyeBeside(panels) { solidViewMenu(document, document.solidSight) }
}

@Composable
private fun SolidCube(document: DesignDocument, modifier: Modifier) {
    val sight = document.solidSight
    if (sight.eye == null) return
    ViewCube(
        turn = { checkNotNull(sight.eye).turn },
        onTurn = { sight.eye = sight.eye?.copy(turn = it) },
        spot = document.cubeSpot,
        modifier = modifier,
        menu = { document.solidKeys.menu(sight) },
        upright = Upright.YUp,
    )
}

/** Which panels are beside a cube at this place, or null in the middle. */
private val CubePlace.side: Edge?
    get() = when (this) {
        CubePlace.TopLeft, CubePlace.BottomLeft -> Edge.Left
        CubePlace.TopRight, CubePlace.BottomRight -> Edge.Right
        CubePlace.Top, CubePlace.Bottom -> null
    }

private val CubePlace.isLow get() = this == CubePlace.BottomLeft || this == CubePlace.Bottom || this == CubePlace.BottomRight

/**
 * How far a cube at [place] stands from the edges: clear of the menus, the tools, the eye and the small view. The panels at its side are
 * [beside] wide, and [added] of that is counted here, not by what stands it beside them.
 */
private fun DesignDocument.edges(place: CubePlace, beside: Dp, added: Dp): PaddingValues {
    val small = small.size.width.let { if (it > 0.dp) it + VIEW_EDGE else it }
    return when (place) {
        CubePlace.TopLeft -> PaddingValues(start = EDGE + added, top = BELOW_MENUS)
        CubePlace.Top -> PaddingValues(top = BELOW_MENUS)
        CubePlace.TopRight -> PaddingValues(
            end = EDGE + added,
            top = if (barRoom.covers(EDGE * 2 + ViewCubeSize + beside)) BELOW_MENUS else EDGE,
        )
        CubePlace.BottomLeft -> PaddingValues(start = EDGE + added, bottom = OVER_EYE)
        CubePlace.Bottom -> PaddingValues(bottom = TOOLS_HIGH + EDGE)
        CubePlace.BottomRight -> PaddingValues(end = EDGE + maxOf(small, added), bottom = OVER_EYE)
    }
}

/** How far into the [view] the panels go that a cube at [place] would stand beside. */
private fun DesignDocument.panelsBefore(place: CubePlace, view: Rect, density: Density): Dp = with(density) {
    val side = place.side ?: return 0.dp
    val reach = (EDGE + OVER_EYE + ViewCubeSize).toPx()
    val near = solidPanels.covered.filter { if (place.isLow) it.bottom > view.bottom - reach else it.top < view.top + reach }
    val deep = near.map { if (side == Edge.Left) it.right - view.left else view.right - it.left }
    deep.filter { it < view.width / 2 }.maxOrNull()?.toDp() ?: 0.dp
}

/** From the cube to what is beside it. The letters of its axes reach up to 7 out of its box as it turns. */
private val EDGE = 10.dp

/** From the foot of the view to the eye. */
private val EYE_EDGE = 8.dp

/** From the foot of the view to the cube, 10 over the eye or the status text. */
private val OVER_EYE = EYE_EDGE + 36.dp + EDGE
