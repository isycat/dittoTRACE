package dittotrace.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.CheckRow
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.PanelSpec
import dittotrace.board.view.Pickable
import dittotrace.board.view.PlacedItem

/** A kind of things that clicks and frames choose or leave alone, as the panel names it. */
internal enum class ClickKind(val words: String, vararg val kinds: Pickable) {
    PARTS("Parts", Pickable.FOOTPRINTS, Pickable.PADS),
    TRACKS("Tracks", Pickable.TRACKS),
    VIAS("Vias", Pickable.VIAS),
    AREAS("Copper areas", Pickable.ZONES, Pickable.RULE_AREAS),
    TEXT("Text", Pickable.TEXTS),
    DRAWINGS("Drawings", Pickable.DRAWINGS, Pickable.DIMENSIONS, Pickable.POINTS),
}

/** What clicks and frames on a board choose. */
internal class ClickKinds {
    private var off: Set<ClickKind> by mutableStateOf(emptySet())

    var choosesLocked: Boolean by mutableStateOf(true)

    /** Whether the panel is asked for while clicks choose everything and nothing calls for it. */
    var isAsked: Boolean by mutableStateOf(false)

    val isEverything: Boolean get() = off.isEmpty() && choosesLocked

    operator fun contains(kind: ClickKind): Boolean = kind !in off

    fun set(kind: ClickKind, isChosen: Boolean) {
        off = if (isChosen) off - kind else off + kind
    }

    fun chooseEverything() {
        off = emptySet()
        choosesLocked = true
    }

    /** Whether a click may mean [item]. All that is in a part means the part. */
    fun allows(item: PlacedItem): Boolean {
        val part = item.footprint
        if (!choosesLocked && (item.item.isLocked || part?.isLocked == true)) return false
        val kind = Pickable.of(item)
        return if (part != null) ClickKind.PARTS !in off else off.none { kind in it.kinds }
    }

    /** The panel for it, or null while nothing calls for it. */
    fun panel(chosen: Int): PanelSpec? {
        if (chosen < 2 && isEverything && !isAsked) return null
        return PanelSpec(CLICKS, "Selection filter", onRename = null, actions = {
            IconButton(
                DittoIcons.Undo,
                "Choose everything again",
                ::chooseEverything,
                enabled = !isEverything,
                why = "clicks choose everything",
            )
        }) { Rows() }
    }

    @Composable
    private fun Rows() = Column(Modifier.fillMaxWidth()) {
        for (kind in ClickKind.entries) {
            CheckRow(kind.words, kind !in off, { set(kind, it) }, Modifier.fillMaxWidth())
        }
        CheckRow("Locked things", choosesLocked, { choosesLocked = it }, Modifier.fillMaxWidth())
    }
}
