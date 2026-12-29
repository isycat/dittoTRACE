package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.SettingsPage

/** The layers of the board, one over another. */
@Suppress("UnusedParameter")
@Composable
internal fun layersPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.LAYERS
    return SettingsPage(page.name, page.title, page.icon())
}
