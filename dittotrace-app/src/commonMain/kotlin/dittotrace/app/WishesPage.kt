package dittotrace.app

import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Switch
import com.isycat.compose.ditto.gridOpacitySetting
import toolkit.appshell.PreferencesPage

/** The page of the preferences about drawing and routing. */
internal fun wishesPage(wishes: Wishes): PreferencesPage = PreferencesPage.of(
    "Drawing and routing",
    TraceIcons.Tracks,
    "How tracks are routed, things selected and moved, and the grid drawn",
) {
    Wishes.Wish.entries.groupBy { it.section }.map { (name, all) ->
        SettingsSection(
            name,
            all.map { wish ->
                Setting(wish.title, wish.explains) { Switch(wishes[wish], { wishes[wish] = it }, wish.title) }
            },
        )
    } + SettingsSection(
        "View",
        listOf(
            gridOpacitySetting(wishes.gridOpacity, { wishes.gridOpacity = it }),
            Setting(BACKGROUND, "Show a soft light behind the schematic and the board") {
                Switch(wishes.hasBackground, { wishes.hasBackground = it }, BACKGROUND)
            },
        ),
    )
}
