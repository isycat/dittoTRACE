package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.SettingsPage

/** Where the parts of the design come from. */
@Suppress("UnusedParameter")
@Composable
internal fun librariesPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.LIBRARIES
    return SettingsPage(page.name, page.title, page.icon())
}
