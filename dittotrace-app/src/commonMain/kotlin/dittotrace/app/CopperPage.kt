package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Switch
import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.Pad
import dittotrace.board.PadShape
import dittotrace.board.TeardropStyle
import dittotrace.board.Via
import dittotrace.board.edited
import dittotrace.board.rules.LeastSizes
import dittotrace.files.Json

/** The smallest sizes that copper can have, and where joins get teardrops. */
@Composable
internal fun copperPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.COPPER
    val edits = remember(design.project, design.board) { RulesEdits(design) }
    val board = remember(edits) { edits.board }
    return SettingsPage(
        page.name,
        page.title,
        page.icon(),
        listOfNotNull(smallestSizes(edits), board?.let { teardrops(edits, it) }),
        onReset = { edits.resetCopper(board) },
    )
}

/** Puts all of the page back as one step. */
private fun RulesEdits.resetCopper(board: Board?) {
    val name = "Restore copper"
    val usual = settings.withUsualSizes()
    if (board == null) return change(name, usual)
    val teardrops = TeardropStyle.DEFAULT
    change(name, board.withTeardrops(atVias = true, { true }) { it.copy(isOn = teardrops.isOn, longest = teardrops.longest) }, usual)
}

private fun smallestSizes(edits: RulesEdits): SettingsSection {
    fun length(key: String) = edits.length("$LEAST.$key") ?: USUAL_SIZES.getValue(key)

    fun set(key: String, length: Int) = edits.set("Change the smallest sizes", "$LEAST.$key", length)

    fun size(name: String, key: String) = lengthSetting(name, length(key), USUAL_SIZES.getValue(key), range = FROM_ZERO) { set(key, it) }
    val isOtherVia = VIA_KEYS.any { length(it) != USUAL_SIZES[it] }
    return SettingsSection(
        "Smallest sizes",
        listOf(
            size("Track", LEAST_TRACK),
            size("Gap between copper", LEAST_GAP),
            Setting(
                "Via and its drill",
                default = inWords(USUAL_SIZES.getValue(LEAST_VIA), USUAL_SIZES.getValue(LEAST_DRILL)).takeIf { isOtherVia },
                onDefault = { edits.change("Restore the smallest via", edits.settings.withUsualSizes(VIA_KEYS)) },
            ) {
                SettingFields {
                    RuleLength("Via", length(LEAST_VIA), null) { set(LEAST_VIA, it) }
                    RuleLength("Drill of a via", length(LEAST_DRILL), null) { set(LEAST_DRILL, it) }
                }
            },
            size("Copper to the edge", LEAST_EDGE),
        ),
    )
}

/** These settings with the smallest sizes at [keys] as they are before anyone sets them. */
internal fun Json.Object.withUsualSizes(keys: Collection<String> = USUAL_SIZES.keys): Json.Object =
    keys.fold(this) { all, key -> all.with("$LEAST.$key", RulesEdits.millimetres(USUAL_SIZES.getValue(key))) }

private const val LEAST = "${RulesEdits.DESIGN}.rules"
private const val LEAST_TRACK = "min_track_width"
private const val LEAST_GAP = "min_clearance"
private const val LEAST_VIA = "min_via_diameter"
private const val LEAST_DRILL = "min_through_hole_diameter"
private const val LEAST_EDGE = "min_copper_edge_clearance"
private val VIA_KEYS = listOf(LEAST_VIA, LEAST_DRILL)

/** The smallest sizes of a design before anyone sets them. */
private val USUAL_SIZES = LeastSizes().run {
    mapOf(LEAST_TRACK to trackWidth, LEAST_GAP to clearance, LEAST_VIA to viaDiameter, LEAST_DRILL to hole, LEAST_EDGE to edgeClearance)
}

private val Pad.isRound get() = stack.shapes.values.firstOrNull()?.kind == PadShape.Kind.CIRCLE

/** Changes the teardrops at the vias and at the pads of this board. */
internal fun Board.withTeardrops(atVias: Boolean, atPads: (Pad) -> Boolean, change: (TeardropStyle) -> TeardropStyle): Board = edited {
    items.forEach { handle, item ->
        if (item is Via && atVias) set(handle, item.copy(teardrops = change(item.teardrops)))
        if (item is Footprint && item.pads.any(atPads)) {
            set(handle, item.copy(pads = item.pads.map { if (atPads(it)) it.copy(teardrops = change(it.teardrops)) else it }))
        }
    }
}

private fun teardrops(edits: RulesEdits, board: Board): SettingsSection {
    val vias = board.all<Via>().map { it.teardrops }.toList()
    val (round, other) = board.all<Footprint>().flatMap {
        it.pads
    }.partition { it.isRound }.toList().map { pads -> pads.map { it.teardrops } }
    fun switch(name: String, styles: List<TeardropStyle>, atVias: Boolean, atPads: (Pad) -> Boolean): Setting {
        val isOn = styles.any { it.isOn }.takeIf { some -> styles.all { it.isOn == some } }
        val change = { on: Boolean -> edits.change("Change teardrops", board.withTeardrops(atVias, atPads) { it.copy(isOn = on) }) }
        val default = OFF.takeIf { isOn != TeardropStyle.DEFAULT.isOn }
        return Setting(name, default = default, onDefault = { change(false) }) { Switch(isOn, change, name, enabled = styles.isNotEmpty()) }
    }
    val longest = (vias + round + other).groupingBy { it.longest }.eachCount().maxByOrNull { it.value }?.key
    return SettingsSection(
        "Teardrops",
        listOf(
            switch("On vias", vias, atVias = true) { false },
            switch("On round pads", round, atVias = false) { it.isRound },
            switch("On other pads", other, atVias = false) { !it.isRound },
            lengthSetting("Longest", longest ?: TeardropStyle.DEFAULT.longest, TeardropStyle.DEFAULT.longest) { length ->
                edits.change("Change teardrops", board.withTeardrops(atVias = true, { true }) { it.copy(longest = length) })
            },
        ),
    )
}

private const val OFF = "Off"
