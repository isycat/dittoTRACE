package dittotrace.app

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.Kind
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SettingsAside
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.Board
import dittotrace.board.DielectricModel
import dittotrace.board.StackLayer
import dittotrace.board.StackSheet

/** The settings of the layer at [index] of the stack of [board], beside the list of its layers. */
internal fun stackAside(edits: RulesEdits, board: Board, index: Int, onClose: () -> Unit): SettingsAside {
    val layer = board.stackup.layers[index]
    val one = LayerEdits(edits, board, index)
    return SettingsAside(one.name, onClose, actions = {
        if (layer.isInsulation) IconButton(DittoIcons.Add, "Add a sheet", one::addSheet, size = IconSize.Small, bare = true)
    }) { key(index) { LayerSettings(one) } }
}

/** What the panel of the layer at [index] of the stack of [board] shows, and what it changes there. */
private class LayerEdits(private val edits: RulesEdits, private val board: Board, private val index: Int) {
    val layer: StackLayer = board.stackup.layers[index]
    val name: String = board.nameOf(layer)

    fun set(change: (StackLayer) -> StackLayer) = edits.change("Change $name", board.withLayer(index, change))

    /** Puts [sheet] in the place of the one that is number [at] in the layer. */
    fun set(at: Int, sheet: StackSheet) = edits.change("Change $name", board.withSheet(index, sheet, at))

    /** Adds a sheet like the last one, whose thickness isn't kept. */
    fun addSheet() = edits.change(
        "Add a sheet",
        board.withLayer(index) { it.copy(sheets = it.sheets + it.sheets.last().copy(isThicknessLocked = false)) },
    )

    fun removeSheet(at: Int) = edits.change(
        "Remove a sheet",
        board.withLayer(index) { layer -> layer.copy(sheets = layer.sheets.filterIndexed { each, _ -> each != at }) },
    )

    @Composable
    fun Use(modifier: Modifier) = UseField(edits, board, layer.layer, name, modifier)
}

@Composable
private fun LayerSettings(one: LayerEdits) {
    val layer = one.layer
    val sheet = layer.sheets.firstOrNull() ?: StackLayer.usualSheet(layer.kind)
    if (layer.isInsulation) return Insulation(one)
    PropertyRows {
        when (layer.kind) {
            StackLayer.Kind.COPPER -> PropertyRow("Use") { one.Use(Modifier.weight(1f)) }
            StackLayer.Kind.SOLDER_MASK -> Looks(sheet, MASK_MATERIALS, MASK_COLOURS) { one.set(0, it) }
            else -> Looks(sheet, PRINT_MATERIALS, PRINT_COLOURS.associateWith { it }) { one.set(0, it) }
        }
        if (layer.hasThickness) Thickness(sheet) { one.set(0, it) }
        if (layer.hasEpsilon) Permittivity(sheet) { one.set(0, it) }
    }
}

/** A core or prepreg, which can be of several sheets. */
@Composable
private fun Insulation(one: LayerEdits) {
    val sheets = one.layer.sheets
    PropertyRows {
        PropertyRow("Type") {
            PanelChoice(TYPES, one.layer.typeName, { type -> one.set { it.copy(typeName = type) } })
        }
        sheets.singleOrNull()?.let { sheet -> Sheet(sheet) { one.set(0, it) } }
    }
    if (sheets.size == 1) {
        Section("Impedance") { PropertyRows { Impedance(sheets.single()) { one.set(0, it) } } }
    } else {
        sheets.forEachIndexed { at, sheet ->
            val name = "Sheet ${at + 1}"
            val remove: @Composable RowScope.() -> Unit = {
                IconButton(DittoIcons.Delete, "Remove ${name.lowercase()}", { one.removeSheet(at) }, size = IconSize.Small, bare = true)
            }
            Section(name, actions = remove) {
                PropertyRows {
                    Sheet(sheet) { one.set(at, it) }
                    Impedance(sheet) { one.set(at, it) }
                }
            }
        }
    }
}

@Composable
private fun Sheet(sheet: StackSheet, onSet: (StackSheet) -> Unit) {
    Looks(sheet, MATERIALS, SHEET_COLOURS.associateWith { it }, onSet)
    Thickness(sheet, onSet)
    SwitchRow("Keep this thickness", sheet.isThicknessLocked, { onSet(sheet.copy(isThicknessLocked = it)) })
}

@Composable
private fun Looks(sheet: StackSheet, materials: List<String>, colours: Map<String, String>, onSet: (StackSheet) -> Unit) {
    PropertyRow("Material") {
        MadeOf("Material", sheet.material, materials.associateWith { it }, Modifier.weight(1f)) { onSet(sheet.copy(material = it)) }
    }
    PropertyRow("Colour") {
        val known = mapOf(StackLayer.NOT_SPECIFIED to StackLayer.NOT_SPECIFIED) + colours
        MadeOf("Colour", sheet.color, known, Modifier.weight(1f)) { onSet(sheet.copy(color = it)) }
    }
}

@Composable
private fun Thickness(sheet: StackSheet, onSet: (StackSheet) -> Unit) = PropertyRow("Thickness") {
    RuleLength("Thickness", sheet.thickness, null) { onSet(sheet.copy(thickness = it)) }
}

@Composable
private fun Impedance(sheet: StackSheet, onSet: (StackSheet) -> Unit) {
    Permittivity(sheet, onSet)
    PropertyRow("Measured at") {
        PlainNumber("Measured at", sheet.frequency / GIGAHERTZ.size, GIGAHERTZ) { onSet(sheet.copy(frequency = it * GIGAHERTZ.size)) }
    }
    PropertyRow("Model") {
        SelectField(MODELS, sheet.model, { onSet(sheet.copy(model = it)) }, "Model", Modifier.weight(1f))
    }
}

@Composable
private fun Permittivity(sheet: StackSheet, onSet: (StackSheet) -> Unit) {
    PropertyRow("Permittivity") { PlainNumber("Permittivity", sheet.epsilon) { onSet(sheet.copy(epsilon = it)) } }
    PropertyRow("Loss") { PlainNumber("Loss", sheet.lossTangent) { onSet(sheet.copy(lossTangent = it)) } }
}

/** A field for a number that is never less than 0. */
@Composable
private fun RowScope.PlainNumber(name: String, value: Double, unit: Measure? = null, onSet: (Double) -> Unit) =
    NumberField(value, { if (it >= 0) onSet(it) }, name, Modifier.weight(1f), unit = unit, step = SMALL_STEP, decimals = DIGITS)

private val GIGAHERTZ = Measure("GHz", Kind.Frequency, 1e9)
private const val SMALL_STEP = 0.01
private const val DIGITS = 4

private val TYPES = listOf(Choice("core", "Core"), Choice("prepreg", "Prepreg"))
private val MODELS = listOf(
    Option(DielectricModel.CONSTANT, "Constant"),
    Option(DielectricModel.DJORDJEVIC_SARKAR, "Djordjevic-Sarkar"),
)

/** The names that job files have for these, as KiCad offers them. */
private val MASK_MATERIALS = listOf(StackLayer.NOT_SPECIFIED, "Epoxy", "Liquid Ink", "Dry Film")
private val PRINT_MATERIALS = listOf(StackLayer.NOT_SPECIFIED, "Liquid Photo", "Direct Printing")
private val SHEET_COLOURS = listOf("FR4 natural", "PTFE natural", "Polyimide", "Phenolic natural", "Aluminum")
