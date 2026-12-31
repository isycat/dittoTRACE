package dittotrace.app

import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import dittotrace.board.ZoneJoin
import dittotrace.board.ZoneStyle
import kotlin.math.roundToLong

/** What new copper areas are like. */
internal fun newAreas(edits: RulesEdits): SettingsSection {
    val style = NewAreas.of(edits.settings)
    val usual = ZoneStyle()
    fun set(changed: ZoneStyle) = edits.change("Change new copper areas", NewAreas.put(changed, edits.settings))
    val hatch = style.hatch
    return SettingsSection(
        "New copper areas",
        listOfNotNull(
            lengthSetting("Clearance", style.clearance, usual.clearance, FROM_ZERO) { set(style.copy(clearance = it)) },
            lengthSetting("Thinnest copper", style.minWidth, usual.minWidth) { set(style.copy(minWidth = it)) },
            choiceSetting("Fill", FILLS, style.mode, usual.mode) { set(style.copy(mode = it)) },
            lengthsSetting("Lines", WIDE_AND_GAP, hatch.width to usual.hatch.width, hatch.gap to usual.hatch.gap) { width, gap ->
                set(style.copy(hatch = hatch.copy(width = width, gap = gap)))
            }.takeIf { style.mode == ZoneStyle.Mode.HATCH },
            choiceSetting("Pads", ALL_PAD_JOINS, style.padJoin, usual.padJoin) { set(style.copy(padJoin = it)) },
            lengthsSetting(
                "Spokes",
                WIDE_AND_GAP,
                style.spokeWidth to usual.spokeWidth,
                style.thermalGap to usual.thermalGap,
            ) { width, gap -> set(style.copy(spokeWidth = width, thermalGap = gap)) },
            optionSetting("Islands", ISLANDS, style.islands, usual.islands) { set(style.copy(islands = it)) },
            below(style, usual) { set(it) }.takeIf { style.islands == ZoneStyle.Islands.REMOVE_SMALL },
        ),
    )
}

/** How small islands are that are removed. */
private fun below(style: ZoneStyle, usual: ZoneStyle, set: (ZoneStyle) -> Unit): Setting {
    val area = style.minIslandArea / SQUARE_MILLIMETRE
    return Setting(
        "Below",
        default = "${usual.minIslandArea / SQUARE_MILLIMETRE} mm²".replace(".0 ", " ").takeIf {
            style.minIslandArea != usual.minIslandArea
        },
        onDefault = { set(style.copy(minIslandArea = usual.minIslandArea)) },
    ) {
        SettingFields {
            NumberField(
                area,
                { if (it > 0) set(style.copy(minIslandArea = (it * SQUARE_MILLIMETRE).roundToLong())) },
                "Islands below",
                Modifier.weight(1f),
                unit = SQUARE_MILLIMETRES,
                step = 1.0,
            )
        }
    }
}

private val FILLS = listOf(Choice(ZoneStyle.Mode.SOLID, "Solid"), Choice(ZoneStyle.Mode.HATCH, "Hatched"))

/** All ways that KiCad joins pads to an area. */
private val ALL_PAD_JOINS = listOf(
    Choice(ZoneJoin.SPOKES, "Spokes"),
    Choice(ZoneJoin.SPOKES_FOR_HOLES, "Spokes if drilled"),
    Choice(ZoneJoin.SOLID, "Solid"),
    Choice(ZoneJoin.NONE, "Apart"),
)
