package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.CubeSpot
import com.isycat.compose.ditto.LocalPanelsKept
import com.isycat.compose.ditto.PanelsKept
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import toolkit.files.Preferences

/** Where panels and bars stand, on every design alike. It is kept in [store] on this computer, or nowhere where that is null. */
internal class KeptPlaces(private val store: Preferences? = null) {
    /** Has the panels in [content] stand where those of [name] stood last. A view of a design has others than the next. */
    @Composable
    fun Kept(name: String, content: @Composable () -> Unit) {
        val kept = remember(name) { store?.let { InStore(it, FILE + name) } } ?: return content()
        CompositionLocalProvider(LocalPanelsKept provides kept, content)
    }

    private class InStore(private val store: Preferences, private val file: String) : PanelsKept {
        override fun read(): String? = store.read(file)?.takeIf { it.isNotEmpty() }

        override fun write(places: String) = store.write(file, places)
    }

    /** The bar called [name], where it stood last. */
    fun bar(name: String) = BarPlace(store?.read(FILE + name + BAR))

    /** The cube of the view called [name], where it stood last, or else where the shared one starts. */
    fun cube(name: String): CubeSpot {
        val kept = store?.read(FILE + name + CUBE)
        val keep = { place: CubePlace -> store?.write(FILE + name + CUBE, place.name) ?: Unit }
        val place = CubePlace.entries.find { it.name == kept } ?: return CubeSpot(onPlace = keep)
        return CubeSpot(place, keep)
    }

    /** Writes down where the [bar] called [name] is, each time it was moved. */
    @Composable
    fun Keep(name: String, bar: BarPlace) {
        if (store != null) LaunchedEffect(bar) { keep(store, name + BAR) { bar.saved } }
    }

    private suspend fun keep(store: Preferences, name: String, saved: () -> String) = snapshotFlow(saved).drop(1).collectLatest {
        // A bar that is being dragged is written down once it stands still.
        delay(STILL)
        store.write(FILE + name, it)
    }

    companion object {
        private const val BAR = "-bar"
        private const val CUBE = "-cube"
        private const val FILE = "dittotrace-places-"
        private const val STILL = 300L

        val OF_COMPUTER: KeptPlaces by lazy { KeptPlaces(Preferences.shared()) }
    }
}
