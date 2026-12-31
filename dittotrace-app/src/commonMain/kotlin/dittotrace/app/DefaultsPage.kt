package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.Kind
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SegmentedToggles
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Switch
import com.isycat.compose.ditto.Text
import dittotrace.board.Board
import dittotrace.board.BoardSetup
import dittotrace.board.Dimension
import dittotrace.board.ZoneStyle
import dittotrace.board.project.BoardDefaults
import dittotrace.board.project.LayerClass
import dittotrace.board.project.NewDimension
import dittotrace.board.project.NewText
import dittotrace.board.project.Restyled
import dittotrace.geometry.Point

/** What lines, texts, dimensions and copper areas are like that are added from now on. */
@Composable
internal fun defaultsPage(design: DesignDocument): SettingsPage {
    val page = SetupPage.DEFAULTS
    val edits = remember(design.project, design.board) { RulesEdits(design) }
    val board = remember(edits) { edits.board }
    val defaults = remember(edits) { BoardDefaults.of(edits.settings) }
    val sections = listOf(textAndLines(edits, board, defaults), dimensions(edits, defaults), newAreas(edits))
    return SettingsPage(
        page.name,
        page.title,
        page.icon(),
        sections,
        onReset = { edits.resetDefaults(board) },
        changed = defaults != BoardDefaults() || sections.any { section -> section.settings.any { it.default != null } },
    )
}

/** Puts all of the page back as one step. */
internal fun RulesEdits.resetDefaults(board: Board?) {
    val name = "Restore the defaults for new things"
    val usual = NewAreas.put(ZoneStyle(), BoardDefaults().putInto(settings))
    if (board == null) change(name, usual) else change(name, board.copy(setup = board.setup.withDashes(Dashes())), usual)
}

private fun RulesEdits.set(defaults: BoardDefaults) = change("Change the defaults for new things", defaults.putInto(settings))

private fun textAndLines(edits: RulesEdits, board: Board?, defaults: BoardDefaults) = SettingsSection(
    "Text and lines",
    listOfNotNull(
        Setting("New things on", others = listOf("Line", "Height", "Width", "Stroke", "Italic", "Upright"), row = {
            ClassNames()
            ClassList(edits, defaults)
            Spacer(Modifier.height(UNDER_LIST))
        }),
        Setting(
            "Also in added parts",
            default = "None".takeIf { defaults.restyled.isNotEmpty() },
            onDefault = { edits.set(defaults.copy(restyled = emptySet())) },
        ) { SegmentedToggles(RESTYLED, defaults.restyled, { edits.set(defaults.copy(restyled = it)) }) },
        board?.let { dashes(edits, it.setup) },
    ),
)

@Composable
private fun ClassNames() = Row(
    Modifier.fillMaxWidth().height(NAMES).padding(start = 12.dp, end = 6.dp),
    Arrangement.spacedBy(APART),
    Alignment.CenterVertically,
) {
    val style = Ditto.type.caption.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
    Text("New things on", Modifier.weight(1f), style, Ditto.colors.onSurfaceVariant)
    for (name in listOf("Line", "Height", "Width", "Stroke")) {
        Text(name, Modifier.width(FIELD).padding(start = Ditto.sizes.fieldPadding), style, Ditto.colors.onSurfaceVariant)
    }
    for (name in listOf("Italic", "Upright")) Text(name, Modifier.width(SWITCH), style, Ditto.colors.onSurfaceVariant)
    Spacer(Modifier.width(AT_END))
}

@Composable
private fun ClassList(edits: RulesEdits, defaults: BoardDefaults) = ItemList(
    CLASSES.map { (of, name) -> ListItem(of, name, trail = { ClassFields(edits, defaults, of, name) }) },
    null,
    {},
    oneColumn = true,
)

/** What is new on the layers of one class: how wide lines are there, and what texts are like where they have looks of their own. */
@Composable
private fun ClassFields(edits: RulesEdits, defaults: BoardDefaults, of: LayerClass, name: String) = Row(
    horizontalArrangement = Arrangement.spacedBy(APART),
    verticalAlignment = Alignment.CenterVertically,
) {
    val text = defaults.texts[of]
    fun set(changed: NewText) = edits.set(defaults.copy(texts = defaults.texts + (of to changed)))
    RuleLength("$name, line", defaults.lines.getValue(of), FIELD, LINES) { edits.set(defaults.copy(lines = defaults.lines + (of to it))) }
    if (text == null) return@Row Spacer(Modifier.width(WITHOUT_TEXTS))
    RuleLength("$name, height of texts", text.size.y, FIELD, SIZES) { set(text.copy(size = Point(text.size.x, it))) }
    RuleLength("$name, width of texts", text.size.x, FIELD, SIZES) { set(text.copy(size = Point(it, text.size.y))) }
    RuleLength("$name, stroke of texts", text.thickness, FIELD, LINES) { set(text.copy(thickness = it)) }
    Switch(text.isItalic, { set(text.copy(isItalic = it)) }, "$name, italic")
    Switch(text.isUpright, { set(text.copy(isUpright = it)) }, "$name, upright")
    Spacer(Modifier.width(AT_END))
}

/** How long the dashes of dashed lines and the gaps between them are, by the width of the line. */
internal data class Dashes(val dash: Double = 12.0, val gap: Double = 3.0)

private const val DASH = "dashed_line_dash_ratio"
private const val DASH_GAP = "dashed_line_gap_ratio"

internal val BoardSetup.dashes: Dashes
    get() = Dashes().run { Dashes(plotting[DASH]?.toDoubleOrNull() ?: dash, plotting[DASH_GAP]?.toDoubleOrNull() ?: gap) }

internal fun BoardSetup.withDashes(dashes: Dashes): BoardSetup {
    fun said(ratio: Double) = "$ratio".removeSuffix(".0")
    return if (dashes == this.dashes) this else copy(plotting = plotting + mapOf(DASH to said(dashes.dash), DASH_GAP to said(dashes.gap)))
}

private fun dashes(edits: RulesEdits, setup: BoardSetup): Setting {
    val now = setup.dashes
    val usual = Dashes()
    fun set(changed: Dashes) = edits.change("Change dashes and gaps", setup.withDashes(changed)).let { }
    return Setting(
        "Dashes and gaps",
        default = "${usual.dash} × / ${usual.gap} ×".replace(".0", "").takeIf { now != usual },
        onDefault = { set(usual) },
    ) {
        SettingFields {
            NumberField(now.dash, { if (it > 0) set(now.copy(dash = it)) }, "Dashes", Modifier.weight(1f), unit = TIMES, word = "Dash")
            NumberField(now.gap, { if (it > 0) set(now.copy(gap = it)) }, "Gaps", Modifier.weight(1f), unit = TIMES, word = "Gap")
        }
    }
}

private fun dimensions(edits: RulesEdits, defaults: BoardDefaults): SettingsSection {
    val now = defaults.dimensions
    val usual = NewDimension()
    fun set(changed: NewDimension) = edits.set(defaults.copy(dimensions = changed))
    return SettingsSection(
        "Dimensions",
        listOf(
            optionSetting("Unit", UNITS, now.unit, usual.unit) { set(now.copy(unit = it)) },
            choiceSetting("Unit behind the number", UNIT_STYLES, now.unitStyle, usual.unitStyle) { set(now.copy(unitStyle = it)) },
            optionSetting("Decimals", DECIMALS, now.precision, usual.precision) { set(now.copy(precision = it)) },
            switchSetting("Drop zeros at the end", now.dropsZeros, usual.dropsZeros) { set(now.copy(dropsZeros = it)) },
            choiceSetting("Text", TEXT_PLACES, now.textPlace, usual.textPlace) { set(now.copy(textPlace = it)) },
            switchSetting("Text along the line", now.keepsTextAligned, usual.keepsTextAligned) { set(now.copy(keepsTextAligned = it)) },
            lengthSetting("Arrow", now.arrowLength, usual.arrowLength, FROM_ZERO) { set(now.copy(arrowLength = it)) },
            lengthSetting("Gap to what is measured", now.extensionOffset, usual.extensionOffset, FROM_ZERO) {
                set(now.copy(extensionOffset = it))
            },
        ),
    )
}

/** What KiCad takes for the width of a line and for the size of a text, in nanometres. */
private val LINES = 1..100_000_000
private val SIZES = 1_000..250_000_000

private val CLASSES = listOf(
    LayerClass.SILK to "Print",
    LayerClass.COPPER to "Copper",
    LayerClass.FABRICATION to "Assembly",
    LayerClass.OTHER to "Other layers",
    LayerClass.EDGES to "Board outline",
    LayerClass.COURTYARD to "Courtyard",
)
private val RESTYLED = listOf(
    Choice(Restyled.FIELDS, "Names"),
    Choice(Restyled.TEXTS, "Texts"),
    Choice(Restyled.SHAPES, "Shapes"),
    Choice(Restyled.DIMENSIONS, "Dimensions"),
    Choice(Restyled.BARCODES, "Barcodes"),
)
private val UNITS = listOf(
    Option(Dimension.Unit.AUTOMATIC, "Automatic"),
    Option(Dimension.Unit.MILLIMETRE, "Millimetres"),
    Option(Dimension.Unit.INCH, "Inches"),
    Option(Dimension.Unit.MIL, "Mils"),
)
private val UNIT_STYLES = listOf(
    Choice(Dimension.UnitStyle.NONE, "None"),
    Choice(Dimension.UnitStyle.BARE, "mm"),
    Choice(Dimension.UnitStyle.IN_BRACKETS, "(mm)"),
)

/** Those that go by the unit are not offered, as in KiCad. A board that has one keeps it until another is chosen. */
private val DECIMALS = Dimension.Precision.entries.filter { !it.dependsOnUnit }.map { Option(it, "${it.places}") }
private val TEXT_PLACES = listOf(Choice(Dimension.TextPlace.OUTSIDE, "Outside"), Choice(Dimension.TextPlace.IN_LINE, "In line"))

/** Says that a number is so many times the width of the line. */
private val TIMES = Measure("×", Kind.Other)
private val NAMES = 28.dp
private val APART = 12.dp
private val FIELD = 84.dp
private val SWITCH = 44.dp
private val AT_END = 8.dp

/** The room of the fields for texts, of which some layers have none. */
private val WITHOUT_TEXTS = 408.dp
private val UNDER_LIST = 10.dp
