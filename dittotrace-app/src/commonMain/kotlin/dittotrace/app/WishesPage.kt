package dittotrace.app

import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Switch
import toolkit.appshell.PreferencesPage

/** The page of the preferences about drawing and routing. */
internal fun wishesPage(wishes: Wishes): PreferencesPage = PreferencesPage.of(
    "Drawing and routing",
    TraceIcons.Tracks,
    "How tracks are routed, and things chosen and moved",
) {
    Wishes.Wish.entries.groupBy { it.section }.map { (name, all) ->
        SettingsSection(
            name,
            all.map { wish ->
                Setting(wish.title, wish.explains) { Switch(wishes[wish], { wishes[wish] = it }, wish.title) }
            },
        )
    }
}
