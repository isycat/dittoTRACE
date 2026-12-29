package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.SettingsPage

/** How areas fill with copper. */
@Suppress("UnusedParameter")
@Composable
internal fun areasPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.AREAS
    return SettingsPage(page.name, page.title, page.icon())
}
