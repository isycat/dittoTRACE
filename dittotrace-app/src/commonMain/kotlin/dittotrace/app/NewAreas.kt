package dittotrace.app

import dittotrace.board.ZoneJoin
import dittotrace.board.ZoneStyle
import dittotrace.files.Json
import dittotrace.geometry.Angle
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** What new copper areas are like by the [settings][Json] of a design, under the names that KiCad has for it. */
internal object NewAreas {
    private const val AT = "${RulesEdits.DESIGN}.defaults.zones"

    /** The style that [settings] give. As in KiCad, what is missing or out of its range is as usual. */
    fun of(settings: Json.Object): ZoneStyle = VALUES.fold(ZoneStyle()) { style, value -> value.read(settings, style) }

    /** The [settings] with [style]. What they say already stays as it is written. */
    fun put(style: ZoneStyle, settings: Json.Object): Json.Object {
        val before = of(settings)
        return VALUES.fold(settings) { json, value ->
            val said = value.write(style)
            if (said == value.write(before)) json else json.with("$AT.${value.name}", said)
        }
    }

    /** One member of the settings, and what it is of a style. */
    private class Value(
        val name: String,
        val range: ClosedRange<Double>,
        val get: (ZoneStyle) -> String,
        val set: ZoneStyle.(Double) -> ZoneStyle,
    ) {
        fun read(settings: Json.Object, style: ZoneStyle): ZoneStyle =
            settings.number("$AT.$name")?.takeIf { it in range }?.let { style.set(it) } ?: style

        fun write(style: ZoneStyle): Json = Json.Number(get(style))
    }

    private fun length(name: String, get: (ZoneStyle) -> Int, least: Double = 0.0, most: Double = MOST, set: ZoneStyle.(Int) -> ZoneStyle) =
        Value(name, least..most, { "${get(it) / FlatEye.BOARD_UNITS}" }) { set((it * FlatEye.BOARD_UNITS).roundToInt()) }

    /** One of [all], of which the settings have the number. */
    private fun <T> choice(name: String, all: List<T>, get: (ZoneStyle) -> T, set: ZoneStyle.(T) -> ZoneStyle) =
        Value(name, 0.0..all.lastIndex.toDouble(), { "${all.indexOf(get(it))}" }) { set(all[it.toInt()]) }

    private fun hatched(change: ZoneStyle.Hatch.(Double) -> ZoneStyle.Hatch): ZoneStyle.(Double) -> ZoneStyle = {
        copy(hatch = hatch.change(it))
    }

    /** The last one is KiCad's outline that isn't drawn at all, which areas don't have here. */
    private val EDGES = listOf(ZoneStyle.Edge.PLAIN, ZoneStyle.Edge.FULLY_HATCHED, ZoneStyle.Edge.HATCHED, ZoneStyle.Edge.PLAIN)

    private const val MOST = 25.0
    private const val LEAST_WIDTH = 0.025
    private const val MOST_SMOOTHING = 3.0
    private const val AREA_UNITS = FlatEye.BOARD_UNITS * FlatEye.BOARD_UNITS
    private val PITCHES = 0.1..2.0

    private val VALUES = listOf(
        length("min_clearance", { it.clearance }) { copy(clearance = it) },
        length("min_thickness", { it.minWidth }, least = LEAST_WIDTH) { copy(minWidth = it) },
        length("thermal_relief_gap", { it.thermalGap }) { copy(thermalGap = it) },
        length("thermal_relief_spoke_width", { it.spokeWidth }) { copy(spokeWidth = it) },
        choice("pad_connection", ZoneJoin.entries, { it.padJoin }) { copy(padJoin = it) },
        choice("remove_islands", ZoneStyle.Islands.entries, { it.islands }) { copy(islands = it) },
        Value("min_island_area", 0.0..Int.MAX_VALUE.toDouble(), { "${it.minIslandArea / AREA_UNITS}" }) {
            copy(minIslandArea = (it * AREA_UNITS).roundToLong())
        },
        choice("fill_mode", ZoneStyle.Mode.entries, { it.mode }) { copy(mode = it) },
        length("hatch_thickness", { it.hatch.width }) { copy(hatch = hatch.copy(width = it)) },
        length("hatch_gap", { it.hatch.gap }) { copy(hatch = hatch.copy(gap = it)) },
        Value("hatch_orientation", -Double.MAX_VALUE..Double.MAX_VALUE, {
            "${it.hatch.angle.degrees}"
        }, hatched { copy(angle = Angle(it)) }),
        Value("hatch_smoothing_level", 0.0..MOST_SMOOTHING, { "${it.hatch.smoothing}" }, hatched { copy(smoothing = it.toInt()) }),
        Value("hatch_smoothing_value", 0.0..1.0, { "${it.hatch.smoothingValue}" }, hatched { copy(smoothingValue = it) }),
        choice("corner_smoothing", ZoneStyle.Corners.entries, { it.corners }) { copy(corners = it) },
        length("corner_radius", { it.cornerRadius }, most = Int.MAX_VALUE / FlatEye.BOARD_UNITS) { copy(cornerRadius = it) },
        choice("border_display_style", EDGES, { it.edge }) { copy(edge = it) },
        length("border_hatch_pitch", { it.edgePitch }, PITCHES.start, PITCHES.endInclusive) { copy(edgePitch = it) },
    )
}
