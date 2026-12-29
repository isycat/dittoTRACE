package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.LabelColumn
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.FileModel
import dittotrace.board.Pad
import dittotrace.board.PadShape
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.LayerSet
import dittotrace.model.compareNatural
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt

/** The pads of the part, by their numbers, with the names of the pins that they are for. */
@Composable
internal fun PadList(document: PartDocument) {
    var search by remember { mutableStateOf("") }
    val tools = document.footprintTools
    val footprint = document.footprint
    val symbol = document.symbol
    val words = search.trim()
    val pads = remember(footprint, symbol, words) {
        val names = if (document.hasSymbol) symbol.pins.associate { it.number to it.name } else emptyMap()
        footprint.pads.map { pad -> pad to if (pad.kind == Pad.Kind.HOLE) "Hole" else names[pad.number].orEmpty() }
            .filter { (pad, name) -> name.contains(words, ignoreCase = true) || pad.number.contains(words, ignoreCase = true) }
            .sortedWith { (a, _), (b, _) -> compareNatural(a.number, b.number) }
    }
    SearchField(search, { search = it }, "Filter pads")
    Tree(
        pads.map { (pad, name) -> TreeItem(pad.id, "${pad.number}  $name".trim(), detail = PadSides.of(pad).words.lowercase()) },
        tools.chosen,
        { tools.chosen = it },
        Modifier.heightIn(max = LONGEST),
        ordered = false,
        lazy = rememberLazyListState(),
        menu = { tools.menus.onChosen() },
        // The name after the number is that of the pin.
        onRename = { id, text ->
            tools.chosen = setOf(id)
            tools.edit("Change number") { if (it is Pad) it.copy(number = text.trim().substringBefore(' ')) else it }
        },
    )
}

/** All about the [pad] that is chosen. */
@Composable
internal fun FootprintPadRows(pad: Pad, tools: FootprintTools) = PropertyRows(column = remember { LabelColumn(PAD_NAMES) }) {
    val shape = pad.stack.main
    val isHole = pad.kind == Pad.Kind.HOLE
    fun set(name: String, change: Pad.() -> Pad) = tools.edit(name) { if (it is Pad) it.change() else it }
    if (!isHole) {
        PropertyRow("Number") { Field(pad.number, { set("Change number") { copy(number = it.trim()) } }, "Number", Modifier.weight(1f)) }
        PropertyRow("Shape") { PadShapeChoice(shape) { kind -> set("Change shape") { withKind(kind) } } }
        PropertyRow("Size") {
            LengthField(shape.size.x, "Size across") { set("Change size") { sized(it, shape.size.y) } }
            if (shape.kind != PadShape.Kind.CIRCLE) {
                LengthField(shape.size.y, "Size down") { set("Change size") { sized(shape.size.x, it) } }
            }
        }
    }
    PropertyRow("Position") {
        PlaceField(pad.at.x, "Position across") { set("Move") { copy(at = Point(it, at.y)) } }
        PlaceField(pad.at.y, "Position down") { set("Move") { copy(at = Point(at.x, it)) } }
    }
    if (shape.kind == PadShape.Kind.ROUNDED_RECTANGLE) {
        PropertyRow("Corner") {
            NumberField(shape.cornerRatio * PERCENT, {
                set("Change corner") { shaped { copy(cornerRatio = it / PERCENT) } }
            }, "Corner", Modifier.weight(1f), unit = Measure.Percent, limits = Limits(0.0, MOST_CORNER))
        }
    }
    if (!isHole) {
        PropertyRow("Sides") {
            SegmentedChoice(PadSides.entries.map { Choice(it, it.words) }, PadSides.of(pad), { set("Change sides") { on(it) } })
        }
    }
    pad.stack.drill?.let { drill ->
        PropertyRow("Hole") {
            LengthField(drill.size.x, "Hole") { width -> set("Change hole") { drilled(width) } }
        }
    }
    if (!isHole) {
        SwitchRow("Mask open", pad.isOn(MASKS), { set("Mask open") { withOwn(MASKS, it) } })
        SwitchRow("Paste", pad.isOn(PASTES), { set("Paste") { withOwn(PASTES, it) } })
    }
}

/** What can be set for all of the [pads] that are chosen: a field says so where they differ. */
@Composable
internal fun SeveralPadsRows(pads: List<Pad>, tools: FootprintTools) = PropertyRows {
    fun set(name: String, change: Pad.() -> Pad) = tools.edit(name) { if (it is Pad) it.change() else it }
    val sizes = pads.map { it.stack.main.size }
    PropertyRow("Size") {
        LengthField(sizes.map { it.x }.distinct().singleOrNull(), "Size across") {
            set("Change size") { sized(it, stack.main.size.y) }
        }
        LengthField(sizes.map { it.y }.distinct().singleOrNull(), "Size down") {
            set("Change size") { sized(if (stack.main.kind == PadShape.Kind.CIRCLE) it else stack.main.size.x, it) }
        }
    }
    val holes = pads.map { it.stack.drill?.size?.x }.distinct()
    if (null !in holes) PropertyRow("Hole") { LengthField(holes.singleOrNull(), "Hole") { set("Change hole") { drilled(it) } } }
}

private fun Pad.sized(across: Int, down: Int): Pad =
    shaped { copy(size = if (kind == PadShape.Kind.CIRCLE) Point(across, across) else Point(across, down)) }

/** This with a hole of that [width], as wide as the pad itself where that has no copper. */
private fun Pad.drilled(width: Int): Pad {
    val now = stack.drill ?: return this
    val drill = now.copy(size = if (now.isSlot) Point(width, now.size.y) else Point(width, width))
    val wide = if (kind == Pad.Kind.HOLE) shaped { copy(size = Point(width, width)) } else this
    return wide.copy(stack = wide.stack.copy(drill = drill))
}

private fun Pad.isOn(layers: LayerSet): Boolean = !(this.layers and layers).isEmpty()

/** This on those of [layers] that are on a side with copper of it, or on none of them. */
private fun Pad.withOwn(layers: LayerSet, isOn: Boolean): Pad {
    if (!isOn) return copy(layers = this.layers - layers)
    val front = layers and LayerSet.FRONT_BOARD_TECHNICAL
    val back = layers and LayerSet.BACK_BOARD_TECHNICAL
    return copy(
        layers = when (PadSides.of(this)) {
            PadSides.FRONT -> this.layers or front
            PadSides.BACK -> this.layers or back
            PadSides.THROUGH -> this.layers or front or back
        },
    )
}

/** What the [text] that is chosen says, and what it is on. */
@Composable
internal fun FootprintTextRows(text: BoardText, tools: FootprintTools) = PropertyRows {
    PropertyRow("Text") {
        Field(text.content.text, { new ->
            if (new.isNotBlank()) {
                tools.edit("Change text") {
                    if (it is BoardText) it.copy(content = it.content.copy(text = new), drawn = null) else it
                }
            }
        }, "Text", Modifier.weight(1f))
    }
    LayerRow(text.layer) { layer -> tools.edit("Change layer") { if (it is BoardText) it.copy(layer = layer) else it } }
}

/** What the [shape] that is chosen is on, and how wide its line is. */
@Composable
internal fun FootprintShapeRows(shape: BoardShape, tools: FootprintTools) = PropertyRows {
    LayerRow(shape.layer) { layer -> tools.edit("Change layer") { if (it is BoardShape) it.copy(layer = layer) else it } }
    PropertyRow("Width") {
        LengthField(shape.graphic.stroke.width, "Width") { width ->
            tools.edit("Change width") {
                if (it is BoardShape) it.copy(graphic = it.graphic.copy(stroke = it.graphic.stroke.copy(width = width))) else it
            }
        }
    }
}

@Composable
private fun LayerRow(layer: Layer, onSet: (Layer) -> Unit) = PropertyRow("On") {
    val known = DRAWN_ON.map { (each, name) -> Option(each, name) }
    val options = if (layer in DRAWN_ON) known else known + Option(layer, "Another layer")
    SelectField(options, layer, onSet, "On", Modifier.weight(1f))
}

/** What the footprint is called, where it is kept, and what it looks like in space. */
@Composable
internal fun FootprintRows(document: PartDocument) = PropertyRows {
    val footprint = document.footprint
    PropertyRow("Name") {
        Field(footprint.source.name, { new ->
            val name = new.trim()
            if (name.isNotEmpty()) document.change("Change name", footprint.copy(source = footprint.source.copy(name = name)))
        }, "Name", Modifier.weight(1f))
    }
    LibraryRow(document)
    PropertyRow("3D model") {
        val shelf = document.design.shelf.all
        val now = (footprint.models.firstOrNull() as? FileModel)?.path.orEmpty()
        val known = remember(shelf, now) {
            val all = shelf.footprints.values.flatMap { it.models }.filterIsInstance<FileModel>().map { it.path } + now
            all.filter { it.isNotEmpty() }.distinct().map { Option(it, it.replace('\\', '/').nameInPath) }
                .sortedWith { a, b -> compareNatural(a.name, b.name) }
        }
        SelectField(listOf(Option("", "None")) + known, now, { path ->
            val place = shelf.footprints.values.flatMap { it.models }.filterIsInstance<FileModel>().find { it.path == path }
            document.change("Change 3D model", footprint.copy(models = listOfNotNull(place)))
        }, "3D model", Modifier.weight(1f))
    }
}

private val LONGEST = 420.dp

/** The names stand narrower than usual here, so that four shapes fit beside them. */
private val PAD_NAMES = 68.dp
private const val PERCENT = 100.0

/** Half of the pad, by which its ends are round. */
private const val MOST_CORNER = 50.0
private val MASKS = LayerSet.of(Layer.FRONT_MASK) + Layer.BACK_MASK
private val PASTES = LayerSet.of(Layer.FRONT_PASTE) + Layer.BACK_PASTE

/** The layers of the front that something of a footprint is drawn on. */
private val DRAWN_ON = linkedMapOf(
    Layer.FRONT_SILK to "Print",
    Layer.FRONT_FABRICATION to "Outline of the part",
    Layer.FRONT_COURTYARD to "Room it needs",
    Layer.FRONT_COPPER to "Copper",
    Layer.FRONT_MASK to "Mask",
    Layer.FRONT_PASTE to "Paste",
)
