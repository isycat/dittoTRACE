package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.SettingsPage

/** The groups of nets, with what their tracks keep to. */
@Suppress("UnusedParameter")
@Composable
internal fun netGroupsPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.NET_GROUPS
    return SettingsPage(page.name, page.title, page.icon())
}
