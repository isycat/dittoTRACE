package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Text
import dittotrace.board.Board
import dittotrace.board.BoardLayers
import dittotrace.board.StackLayer
import dittotrace.board.StackSheet
import dittotrace.board.editing.StackDielectric
import dittotrace.board.editing.StackSettings
import dittotrace.board.rules.LeastSizes
import dittotrace.files.Json
import dittotrace.model.Layer

/** The layers of the board, one over another, and the smallest sizes on them. */
@Composable
internal fun layersPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.LAYERS
    val edits = remember(design.project, design.board) { RulesEdits(design) }
    val board = remember(edits) { edits.board }
    if (board == null) {
        return SettingsPage(
            page.name,
            page.title,
            page.icon(),
            listOf(
                SettingsSection("Stack") {
                    EmptyState("There is no board yet")
                },
                smallestSizes(edits),
            ),
            onReset = edits::resetSizes,
        )
    }
    val presets = remember(edits) { StackChoice(design, edits, board) }
    val stack = SettingsSection("Stack", action = { Button("Add a layer", presets::addLayers, icon = DittoIcons.Add) }) {
        StackPresetRow(presets)
        val colours = design.sight.showing.colours
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
            board.stackup.layers.forEachIndexed { index, layer ->
                if (layer.kind == StackLayer.Kind.SOLDER_PASTE) return@forEachIndexed
                val own = if (layer.kind == StackLayer.Kind.SOLDER_MASK) INK_OF[layer.sheets.firstOrNull()?.color] else null
                val seen = if (layer.kind == StackLayer.Kind.DIELECTRIC) CORE else Color(colours[layer.layer] or OPAQUE_INK)
                StackRow(edits, board, index, own ?: seen)
            }
        }
    }
    return SettingsPage(page.name, page.title, page.icon(), listOf(stack, smallestSizes(edits)), onReset = edits::resetSizes)
}

/** The stack has presets for this, so only the smallest sizes are put back. */
private fun RulesEdits.resetSizes() = change("Restore the smallest sizes", settings.withUsualSizes())

/** This with two more copper layers in its middle, which share the place of what is between those there. */
internal fun StackSettings.withTwoMore(): StackSettings {
    val middle = dielectrics.size / 2
    val split = dielectrics[middle]
    val inner = StackLayer.COPPER_THICKNESS
    val left = split.sheets.sumOf { it.thickness } - 2 * inner
    val sheet = split.sheets.first()
    val thin = StackDielectric("prepreg", listOf(sheet.copy(thickness = left / SHARES)))
    val core = StackDielectric("core", listOf(sheet.copy(thickness = left - 2 * (left / SHARES))))
    return copy(
        copper = copper.take(middle + 1) + listOf(inner, inner) + copper.drop(middle + 1),
        dielectrics = dielectrics.take(middle) + listOf(thin, core, thin) + dielectrics.drop(middle + 1),
    )
}

/** One of so many shares of what is there goes to each side of the new core. */
private const val SHARES = 5

/** This board with [sheet] as what the layer at [index] of its stack is of. */
internal fun Board.withSheet(index: Int, sheet: StackSheet): Board {
    val layers = stackup.layers.mapIndexed { at, layer ->
        if (at ==
            index
        ) {
            layer.copy(sheets = listOf(sheet) + layer.sheets.drop(1))
        } else {
            layer
        }
    }
    val changed = stackup.copy(layers = layers)
    return copy(setup = setup.copy(stackup = changed, thickness = changed.thickness))
}

@Composable
private fun StackRow(edits: RulesEdits, board: Board, index: Int, color: Color) {
    val layer = board.stackup.layers[index]
    val sheet = layer.sheets.firstOrNull() ?: StackLayer.usualSheet(layer.kind)
    val name = layer.inWords()
    fun set(changed: StackSheet) = edits.change("Change $name", board.withSheet(index, changed))
    Row(
        Modifier.fillMaxWidth().background(
            Ditto.colors.surfaceContainer,
            RoundedCornerShape(4.dp),
        ).heightIn(min = 36.dp).padding(horizontal = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Icon(TraceIcons.Swatch, null, tint = color)
        Text(name, Modifier.width(104.dp))
        if (layer.layer.isCopper) UseField(edits, board, layer.layer, name) else Spacer(Modifier.width(USE))
        when (layer.kind) {
            StackLayer.Kind.COPPER -> SelectField(listOf(Option("", "Copper")), "", {}, "What $name is of", Modifier.width(MATERIAL))
            StackLayer.Kind.DIELECTRIC -> Material(name, sheet.material, MATERIALS.associateWith { it }) { set(sheet.copy(material = it)) }
            StackLayer.Kind.SILKSCREEN -> Material(name, sheet.color, INKS) { set(sheet.copy(color = it)) }
            else -> Material(name, sheet.color, MASKS) { set(sheet.copy(color = it)) }
        }
        RuleLength("How thick $name is", if (layer.hasThickness) sheet.thickness else PRINT) {
            if (layer.hasThickness) set(sheet.copy(thickness = it))
        }
    }
}

@Composable
private fun UseField(edits: RulesEdits, board: Board, layer: Layer, name: String) = SelectField(
    USES.map { (use, words) -> Option(use, words) },
    board.layers.use(layer),
    { edits.change("Change what $name is for", board.copy(layers = board.layers.copy(uses = board.layers.uses + (layer to it)))) },
    "What $name is for",
    Modifier.width(USE),
)

/** What a layer is of, one of [known] or what else the board says. */
@Composable
private fun RowScope.Material(name: String, now: String, known: Map<String, String>, onSet: (String) -> Unit) {
    val all = if (now.isEmpty() || now in known) known else known + (now to now)
    SelectField(
        all.map { (value, words) -> Option(value, words) },
        now.ifEmpty { StackLayer.NOT_SPECIFIED },
        onSet,
        "What $name is of",
        Modifier.width(MATERIAL),
        placeholder = StackLayer.NOT_SPECIFIED,
    )
}

private fun StackLayer.inWords(): String = when (layer) {
    Layer.FRONT_SILK -> "Front print"
    Layer.BACK_SILK -> "Back print"
    Layer.FRONT_MASK -> "Front mask"
    Layer.BACK_MASK -> "Back mask"
    else -> if (layer.isCopper) nameOf(layer) else typeName.ifEmpty { "core" }.replaceFirstChar(Char::uppercase)
}

private fun smallestSizes(edits: RulesEdits): SettingsSection {
    fun length(key: String) = edits.length("$LEAST.$key") ?: USUAL_SIZES.getValue(key)

    fun set(key: String, length: Int) = edits.set("Change the smallest sizes", "$LEAST.$key", length)

    fun size(name: String, key: String) = lengthSetting(name, length(key), USUAL_SIZES.getValue(key), least = 0) { set(key, it) }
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
                RuleLength("Via", length(LEAST_VIA)) { set(LEAST_VIA, it) }
                RuleLength("Drill of a via", length(LEAST_DRILL)) { set(LEAST_DRILL, it) }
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

/** How thick print is, which a board doesn't say. */
private const val PRINT = 10_000
private const val OPAQUE_INK = 0xFF000000.toInt()
private val CORE = Color(0xFF54524A)
private val USE = 112.dp
private val MATERIAL = 124.dp

private val USES = mapOf(
    BoardLayers.Use.SIGNAL to "Signal",
    BoardLayers.Use.GROUND to "Ground",
    BoardLayers.Use.POWER to "Power",
    BoardLayers.Use.MIXED to "Mixed",
    BoardLayers.Use.JUMPER to "Jumper",
)
private val MATERIALS = listOf("FR4", "Polyimide", "Aluminum", "Kapton")
private val INKS = listOf("White", "Black", "Yellow", "Red", "Green", "Blue").associateWith { "Ink, ${it.lowercase()}" }
private val MASKS = listOf("Green", "Red", "Blue", "Black", "White", "Yellow").associateWith { it } + ("Purple" to "Violet")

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
