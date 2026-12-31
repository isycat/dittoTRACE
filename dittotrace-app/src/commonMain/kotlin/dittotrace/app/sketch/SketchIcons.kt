package dittotrace.app.sketch

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The outlined Material Icon (Apache License 2.0) of a size that follows another, for the copy of [SketchSizes] alone. */
internal object SketchIcons {
    val Link: ImageVector by lazy {
        material(
            "M17 7h-4v2h4c1.65 0 3 1.35 3 3s-1.35 3 -3 3h-4v2h4c2.76 0 5 -2.24 5 -5s-2.24 -5 -5 -5zM11 15L7 15c-1.65 0 -3 -1.35 -3 -3s1.35 -3 3 -3h4L11 7L7 7c-2.76 0 -5 2.24 -5 5s2.24 5 5 5h4v-2zM8 11h8v2L8 13z",
        )
    }

    private fun material(vararg paths: String): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            for (path in paths) addPath(addPathNodes(path), fill = SolidColor(Color.Black))
        }.build()
}
