package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.PanelPlaces
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import toolkit.files.Preferences

/** Where panels and bars stand, on every design alike. It is kept in [store] on this computer, or nowhere where that is null. */
internal class KeptPlaces(private val store: Preferences? = null) {
    /** Panels that stand where those called [name] stood last, or as they are given where there were none. */
    fun panels(name: String, left: List<String>, right: List<String>, folded: Set<String> = emptySet()) =
        PanelPlaces(left, right, folded, emptyMap(), store?.read(FILE + name)?.takeIf { it.isNotEmpty() })

    /** The bar called [name], where it stood last. */
    fun bar(name: String) = BarPlace(store?.read(FILE + name))

    /** Writes down where [panels] and [bar] are, each time they were moved. */
    @Composable
    fun Keep(name: String, panels: PanelPlaces, bar: BarPlace? = null) {
        if (store == null) return
        LaunchedEffect(panels) { keep(store, name) { panels.saved } }
        if (bar != null) LaunchedEffect(bar) { keep(store, name + BAR) { bar.saved } }
    }

    private suspend fun keep(store: Preferences, name: String, saved: () -> String) = snapshotFlow(saved).drop(1).collectLatest {
        // A panel that is being dragged is written down once it stands still.
        delay(STILL)
        store.write(FILE + name, it)
    }

    companion object {
        /** What the name of a bar adds to that of the panels beside it. */
        const val BAR = "-bar"
        private const val FILE = "dittotrace-places-"
        private const val STILL = 300L

        val OF_COMPUTER: KeptPlaces by lazy { KeptPlaces(Preferences.shared()) }
    }
}
