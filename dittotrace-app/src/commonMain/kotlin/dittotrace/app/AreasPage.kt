package dittotrace.app

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.SelectField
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
import dittotrace.board.ViaFinish
import dittotrace.board.ZoneJoin
import dittotrace.board.ZoneStyle
import dittotrace.files.Json
import dittotrace.painting.FlatEye

/** What new copper areas are like, where joins get teardrops, and what covers the vias. */
@Composable
internal fun areasPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.AREAS
    val edits = remember(design.project, design.board) { RulesEdits(design) }
    val board = remember(edits) { edits.board }
    return SettingsPage(
        page.name,
        page.title,
        page.icon(),
        listOfNotNull(newAreas(edits), board?.let { teardrops(edits, it) }, board?.let { vias(edits, it) }),
        onReset = { edits.resetAreas(board) },
    )
}

/** Puts all of the page back as one step. */
private fun RulesEdits.resetAreas(board: Board?) {
    val name = "Restore areas and copper"
    val usual = NewAreas.put(ZoneStyle(), settings)
    if (board == null) return change(name, usual)
    val teardrops = TeardropStyle.DEFAULT
    val plain = board.withTeardrops(atVias = true, { true }) { it.copy(isOn = teardrops.isOn, longest = teardrops.longest) }
    change(name, plain.copy(setup = plain.setup.copy(vias = ViaFinish())), usual)
}

/** What new copper areas are like by the [settings][Json] of a design. */
internal object NewAreas {
    private const val AT = "${RulesEdits.DESIGN}.defaults.zones"

    fun of(settings: Json.Object): ZoneStyle {
        val usual = ZoneStyle()
        fun length(name: String, usual: Int) = settings.number("$AT.$name")?.let { (it * FlatEye.BOARD_UNITS).toInt() } ?: usual
        return usual.copy(
            clearance = length("min_clearance", usual.clearance),
            minWidth = length("min_thickness", usual.minWidth),
            thermalGap = length("thermal_gap", usual.thermalGap),
            spokeWidth = length("thermal_width", usual.spokeWidth),
            padJoin = ZoneJoin.entries.find { it.name == settings.text("$AT.pads") } ?: usual.padJoin,
            islands = ZoneStyle.Islands.entries.find { it.name == settings.text("$AT.islands") } ?: usual.islands,
        )
    }

    fun put(style: ZoneStyle, settings: Json.Object): Json.Object = mapOf(
        "min_clearance" to RulesEdits.millimetres(style.clearance),
        "min_thickness" to RulesEdits.millimetres(style.minWidth),
        "thermal_gap" to RulesEdits.millimetres(style.thermalGap),
        "thermal_width" to RulesEdits.millimetres(style.spokeWidth),
        "pads" to Json.Text(style.padJoin.name),
        "islands" to Json.Text(style.islands.name),
    ).entries.fold(settings) { json, (name, value) -> json.with("$AT.$name", value) }
}

private fun newAreas(edits: RulesEdits): SettingsSection {
    val style = NewAreas.of(edits.settings)
    val usual = ZoneStyle()
    val isOtherSpoke = style.spokeWidth != usual.spokeWidth || style.thermalGap != usual.thermalGap
    fun set(changed: ZoneStyle) = edits.change("Change new copper areas", NewAreas.put(changed, edits.settings))
    return SettingsSection(
        "New copper areas",
        listOf(
            lengthSetting("Clearance", style.clearance, usual.clearance, least = 0) { set(style.copy(clearance = it)) },
            lengthSetting("Thinnest copper", style.minWidth, usual.minWidth) { set(style.copy(minWidth = it)) },
            Setting(
                "Pads",
                default = PAD_JOINS.find { it.value == usual.padJoin }?.name.takeIf { style.padJoin != usual.padJoin },
                onDefault = { set(style.copy(padJoin = usual.padJoin)) },
            ) {
                ButtonGroup(
                    PAD_JOINS,
                    style.padJoin,
                    { set(style.copy(padJoin = it)) },
                )
            },
            Setting(
                "Spokes",
                default = inWords(usual.spokeWidth, usual.thermalGap).takeIf { isOtherSpoke },
                onDefault = { set(style.copy(spokeWidth = usual.spokeWidth, thermalGap = usual.thermalGap)) },
            ) {
                RuleLength("Spokes, wide", style.spokeWidth, word = WIDE_AND_GAP.first) { set(style.copy(spokeWidth = it)) }
                RuleLength("Spokes, gap", style.thermalGap, word = WIDE_AND_GAP.second) { set(style.copy(thermalGap = it)) }
            },
            Setting(
                "Islands",
                default = ISLANDS.find { it.value == usual.islands }?.name.takeIf { style.islands != usual.islands },
                onDefault = { set(style.copy(islands = usual.islands)) },
            ) {
                SelectField(
                    ISLANDS,
                    style.islands,
                    { set(style.copy(islands = it)) },
                    "Islands",
                    Modifier.width(MENU),
                )
            },
        ),
    )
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

private fun vias(edits: RulesEdits, board: Board): SettingsSection {
    val finish = board.setup.vias
    fun set(changed: ViaFinish) = edits.change("Change vias", board.copy(setup = board.setup.copy(vias = changed)))
    return SettingsSection(
        "Vias",
        listOf(
            Setting(
                "Covered by mask",
                default = "Both sides".takeIf { !finish.hasFrontMask || !finish.hasBackMask },
                onDefault = { set(finish.copy(hasFrontMask = true, hasBackMask = true)) },
            ) {
                ButtonGroup(
                    listOf(
                        Choice(true to true, "Both sides"),
                        Choice(true to false, "Front"),
                        Choice(false to true, "Back"),
                        Choice(false to false, "No"),
                    ),
                    finish.hasFrontMask to finish.hasBackMask,
                    { (front, back) -> set(finish.copy(hasFrontMask = front, hasBackMask = back)) },
                )
            },
            Setting(
                "Filled",
                default = OFF.takeIf {
                    finish.isFilled
                },
                onDefault = {
                    set(finish.copy(isFilled = false))
                },
            ) { Switch(finish.isFilled, { set(finish.copy(isFilled = it)) }, "Filled") },
        ),
    )
}

private const val OFF = "Off"
private val MENU = 200.dp
