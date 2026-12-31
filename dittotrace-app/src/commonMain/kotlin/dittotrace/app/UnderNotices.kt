package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.isycat.editormodule.host.HostDocuments
import toolkit.ui.LocalPopupPlaces
import toolkit.ui.NOTICE_TOP
import kotlin.math.roundToInt

/** How far under the title bar the window's notices hang: 8 under the menus of a view, where there are any. They move nothing there. */
internal fun noticeTop(state: HostDocuments): Dp = when (state.front) {
    is DesignDocument, is PartDocument -> VIEW_EDGE + MENUS_HIGH + NOTICE_TOP
    else -> NOTICE_TOP
}

/** How high the shared bars at the top of a view are. */
private val MENUS_HIGH = 34.dp

/** Has what the view itself says at its top stand below a notice of the window that is there. */
@Composable
internal fun Modifier.underNotices(): Modifier {
    val places = LocalPopupPlaces.current ?: return this
    return layout { measurable, constraints ->
        val told = measurable.measure(constraints)
        layout(told.width, told.height) {
            val area = coordinates?.let { Rect(it.positionInWindow(), IntSize(told.width, told.height).toSize()) } ?: Rect.Zero
            val covered = places.underNotices(area).top - area.top
            told.place(0, if (covered > 0) covered.roundToInt() + NOTICE_TOP.roundToPx() else 0)
        }
    }
}
