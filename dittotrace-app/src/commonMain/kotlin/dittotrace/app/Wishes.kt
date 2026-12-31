package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.GridLook
import dittotrace.routing.RoutingSettings
import toolkit.files.Preferences

/** How the person who draws wants it, in all designs. It is kept in [store] on this computer, or nowhere where that is null. */
internal class Wishes(private val store: Preferences? = null) {
    /** One thing that is wanted or not, and what [explains] it. */
    enum class Wish(val section: String, val title: String, val explains: String) {
        PUSH("Routing", "Push tracks aside", "Tracks and vias in the way move over. Locked ones stay."),
        TIDY("Routing", "Tidy loops", "Removes the old track when a new one makes a loop"),
        NARROW("Routing", "Narrow at small pads", "A wide track gets thinner just before the pad"),
        FRONT_FIRST("Selecting", "Clicks select from the front layer first", "Hold the click for a list of everything there"),
        AT_POINTER("Selecting", "Keys act on what is under the pointer", "Off, they act only on what you have selected"),
        TRACKS_STAY("Moving parts", "Tracks follow", "On the board, tracks follow the part"),
        WIRES_STAY("Moving parts", "Wires follow", "In the schematic, wires follow and stay square"),
        ASKS_TO_JOIN("Moving parts", "Ask before joining two nets", "When a move makes them touch"),
    }

    /** Those that are off. All are on until someone switches them off. */
    private var off: Set<Wish> by mutableStateOf(
        store?.read(FILE).orEmpty().lines().mapNotNullTo(HashSet()) { line -> Wish.entries.find { it.name == line } },
    )

    private var opacity: Float by mutableFloatStateOf(store?.read(GRID)?.trim()?.toFloatOrNull()?.coerceIn(0f, 1f) ?: GridLook.OPACITY)

    /** How strongly the grid of every view is drawn, from 0, where it isn't, to 1. */
    var gridOpacity: Float
        get() = opacity
        set(value) {
            opacity = value.coerceIn(0f, 1f)
            store?.write(GRID, "$opacity")
        }

    private var isLit: Boolean by mutableStateOf(store?.read(BACKGROUND)?.trim() != OFF)

    /** Whether a soft light is behind a schematic and a board, flat or in space, so that a dark board stands out. */
    var hasBackground: Boolean
        get() = isLit
        set(value) {
            isLit = value
            store?.write(BACKGROUND, if (value) ON else OFF)
        }

    private var isByType: Boolean by mutableStateOf(store?.read(BY_TYPE)?.trim() != OFF)

    /** Whether the many parts of one type on a sheet stand in one row of the list of sheets. */
    var groupsByType: Boolean
        get() = isByType
        set(value) {
            isByType = value
            store?.write(BY_TYPE, if (value) ON else OFF)
        }

    operator fun get(wish: Wish): Boolean = wish !in off

    operator fun set(wish: Wish, isOn: Boolean) {
        off = if (isOn) off - wish else off + wish
        store?.write(FILE, off.sorted().joinToString("\n") { it.name })
    }

    /** How tracks are routed at first. */
    fun routing() = RoutingSettings(removesLoops = this[Wish.TIDY], narrowsAtPads = this[Wish.NARROW]).withPush(this[Wish.PUSH])

    companion object {
        private const val FILE = "dittotrace-drawing"
        private const val GRID = "dittotrace-grid-opacity"
        private const val BACKGROUND = "dittotrace-background"
        private const val BY_TYPE = "dittotrace-group-by-type"
        private const val ON = "on"
        private const val OFF = "off"

        /** Those of who works on this computer. */
        val OF_COMPUTER: Wishes by lazy { Wishes(Preferences.shared()) }
    }
}
