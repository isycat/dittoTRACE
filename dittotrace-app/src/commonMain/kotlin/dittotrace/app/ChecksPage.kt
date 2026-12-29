package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.SettingsPage

/** What is looked for in the design, and how grave it is. */
@Suppress("UnusedParameter")
@Composable
internal fun checksPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.CHECKS
    return SettingsPage(page.name, page.title, page.icon())
}
