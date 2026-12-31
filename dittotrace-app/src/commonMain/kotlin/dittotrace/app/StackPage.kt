package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.Refusal
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import dittotrace.board.Board
import dittotrace.board.BoardLayers
import dittotrace.board.StackLayer
import dittotrace.board.StackSheet
import dittotrace.model.Layer
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt

/** What the board is made of, one layer over another, and how thick that is together. */
@Composable
internal fun stackPage(design: DesignDocument): SettingsPage {
    val page = SetupPage.STACK
    val edits = remember(design.project, design.board) { RulesEdits(design) }
    val board = remember(edits) { edits.board }
        ?: return SettingsPage(page.name, page.title, page.icon(), listOf(SettingsSection(page.title) { EmptyState(NO_BOARD) }))
    val presets = remember(edits) { StackChoice(design, edits, board) }
    val stack = board.stackup
    val layers = Setting("Layers", others = listOf("Preset", "Thickness", "Material", "Colour"), row = {
        StackPresetRow(presets)
        StackList(design, edits, board)
        Spacer(Modifier.height(UNDER_LIST))
    })
    val settings = listOf(
        layers,
        Setting("Whole thickness") { SettingFields { WholeThickness(edits, board) } },
        switchSetting("Controlled impedance", stack.hasDielectricConstraints) {
            edits.change("Change the stack", board.setup.copy(stackup = stack.copy(hasDielectricConstraints = it)))
        },
    )
    val section = SettingsSection(page.title, settings, action = { Button("Add a layer", presets::addLayers, icon = DittoIcons.Add) })
    val picked = design.setup.layer?.takeIf { it in stack.layers.indices }
    return SettingsPage(
        page.name,
        page.title,
        page.icon(),
        listOf(section),
        aside = picked?.let { stackAside(edits, board, it) { design.setup.layer = null } },
    )
}

internal const val NO_BOARD = "There is no board yet"

@Composable
private fun RowScope.WholeThickness(edits: RulesEdits, board: Board) = NumberField(
    board.stackup.thickness / FlatEye.BOARD_UNITS,
    { value -> board.withThickness((value * FlatEye.BOARD_UNITS).roundToInt())?.let { edits.change("Change the whole thickness", it) } },
    "Whole thickness",
    Modifier.weight(1f),
    unit = Measure.Millimetres,
    step = THICKNESS_STEP,
    decimals = THICKNESS_DECIMALS,
    enabled = board.stackup.layers.any { layer -> layer.isInsulation && layer.sheets.any { !it.isThicknessLocked } },
)

@Composable
private fun StackList(design: DesignDocument, edits: RulesEdits, board: Board) {
    var renaming by remember { mutableStateOf<Int?>(null) }
    val layers = board.stackup.layers
    val rows = layers.mapIndexedNotNull { index, layer ->
        if (layer.kind == StackLayer.Kind.SOLDER_PASTE) return@mapIndexedNotNull null
        val name = board.nameOf(layer)
        ListItem(index, name, icon = TraceIcons.Swatch, color = design.swatch(layer), trail = { StackFields(edits, board, index) })
    }
    ItemList(
        rows,
        design.setup.layer,
        { design.setup.layer = it },
        menu = { index ->
            if (layers[index].layer.isCopper) listOf(MenuItem("Rename", DittoIcons.Edit, keys = "F2") { renaming = index }) else emptyList()
        },
        naming = renaming,
        onName = { index, typed ->
            renaming = null
            if (typed != null) edits.change("Rename ${board.nameOf(layers[index])}", board.withName(layers[index].layer, typed))
        },
        check = { index, typed -> board.nameProblem(layers[index].layer, typed)?.let(::Refusal) },
        oneColumn = true,
    )
}

/** What stands for [layer] of the stack in the list and in the picture. */
internal fun DesignDocument.swatch(layer: StackLayer): Color = when (layer.kind) {
    StackLayer.Kind.DIELECTRIC -> CORE
    StackLayer.Kind.SOLDER_MASK -> INK_OF[layer.sheets.firstOrNull()?.color]
    else -> null
} ?: Color(sight.showing.colours[layer.layer] or OPAQUE_INK)

@Composable
private fun StackFields(edits: RulesEdits, board: Board, index: Int) {
    val layer = board.stackup.layers[index]
    val sheet = layer.sheets.firstOrNull() ?: StackLayer.usualSheet(layer.kind)
    val name = board.nameOf(layer)
    fun set(changed: StackSheet) = edits.change("Change $name", board.withSheet(index, changed))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (layer.layer.isCopper) UseField(edits, board, layer.layer, name) else Spacer(Modifier.width(USE))
        when (layer.kind) {
            StackLayer.Kind.COPPER -> ReadValue("Copper", Modifier.width(MATERIAL).padding(start = Ditto.sizes.fieldPadding))
            StackLayer.Kind.DIELECTRIC -> Material(name, sheet.material, MATERIALS.associateWith { it }) { set(sheet.copy(material = it)) }
            StackLayer.Kind.SILKSCREEN -> Material(name, sheet.color, INKS) { set(sheet.copy(color = it)) }
            else -> Material(name, sheet.color, MASK_COLOURS) { set(sheet.copy(color = it)) }
        }
        if (layer.hasThickness) {
            RuleLength("How thick $name is", sheet.thickness) { set(sheet.copy(thickness = it)) }
        } else {
            // Print is not counted in how thick a board is, and files have no thickness of it.
            Spacer(Modifier.width(LENGTH))
        }
        Spacer(Modifier.width(AT_END))
    }
}

@Composable
internal fun UseField(edits: RulesEdits, board: Board, layer: Layer, name: String, modifier: Modifier = Modifier.width(USE)) = SelectField(
    USES.map { (use, words) -> Option(use, words) },
    board.layers.use(layer),
    { edits.change("Change what $name is for", board.copy(layers = board.layers.copy(uses = board.layers.uses + (layer to it)))) },
    "What $name is for",
    modifier,
)

@Composable
private fun Material(name: String, now: String, known: Map<String, String>, onSet: (String) -> Unit) =
    MadeOf("What $name is of", now, known, Modifier.width(MATERIAL), onSet)

/** What something is of, or the colour it has: one of [known], or what else the board says. */
@Composable
internal fun MadeOf(name: String, now: String, known: Map<String, String>, modifier: Modifier, onSet: (String) -> Unit) {
    val all = if (now.isEmpty() || now in known) known else known + (now to now)
    SelectField(
        all.map { (value, words) -> Option(value, words) },
        now.ifEmpty { StackLayer.NOT_SPECIFIED },
        onSet,
        name,
        modifier,
        placeholder = StackLayer.NOT_SPECIFIED,
    )
}

private const val OPAQUE_INK = 0xFF000000.toInt()
private val CORE = Color(0xFF54524A)
private val USE = 112.dp
private val MATERIAL = 124.dp

/** What is free behind the fields of a layer. */
private val AT_END = 112.dp
private val UNDER_LIST = 10.dp
private const val THICKNESS_STEP = 0.01
private const val THICKNESS_DECIMALS = 4

private val USES = mapOf(
    BoardLayers.Use.SIGNAL to "Signal",
    BoardLayers.Use.GROUND to "Ground",
    BoardLayers.Use.POWER to "Power",
    BoardLayers.Use.MIXED to "Mixed",
    BoardLayers.Use.JUMPER to "Jumper",
)
internal val MATERIALS = listOf("FR4", "Polyimide", "Aluminum", "Kapton")
internal val PRINT_COLOURS = listOf("White", "Black", "Yellow", "Red", "Green", "Blue")
private val INKS = PRINT_COLOURS.associateWith { "Ink, ${it.lowercase()}" }
internal val MASK_COLOURS = listOf("Green", "Red", "Blue", "Black", "White", "Yellow").associateWith { it } + ("Purple" to "Violet")

/** What a mask of each colour looks like. */
private val INK_OF = mapOf(
    "Green" to Color(0xFF2F6B4A),
    "Red" to Color(0xFF9B3A3A),
    "Blue" to Color(0xFF2F4F8F),
    "Black" to Color(0xFF26252B),
    "White" to Color(0xFFE4E3EA),
    "Yellow" to Color(0xFFB79A3A),
    "Purple" to Color(0xFF4B3F8F),
)
