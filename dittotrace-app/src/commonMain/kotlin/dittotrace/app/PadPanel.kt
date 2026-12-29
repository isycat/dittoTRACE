package dittotrace.app

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.LabelColumn
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.Drill
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.Nets
import dittotrace.board.Pad
import dittotrace.board.PadShape
import dittotrace.board.ZoneJoin
import dittotrace.board.editing.ChangeItems
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.LayerSet
import dittotrace.model.compareNatural
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt

/** Where the copper of a pad is. */
internal enum class PadSides(val words: String) {
    FRONT("Front"),
    BACK("Back"),
    THROUGH("Through"),
    ;

    companion object {
        fun of(pad: Pad): PadSides = when {
            pad.hasHole -> THROUGH
            Layer.FRONT_COPPER in pad.layers -> FRONT
            else -> BACK
        }
    }
}

/** The pad that is chosen, as the [index]th of its [part], which has this [handle]. */
internal class ChosenPad(val handle: Int, val part: Footprint, val index: Int) {
    val pad: Pad get() = part.pads[index]
    val name: String get() = if (pad.kind == Pad.Kind.HOLE) part.title else "${part.title}, pad ${pad.number}"
}

/** The pad that alone is chosen, or null. */
internal val BoardChoice.chosenPad: ChosenPad?
    get() {
        val index = pad ?: return null
        val handle = items.singleOrNull() ?: return null
        val part = view?.board?.items?.find(handle) as? Footprint ?: return null
        return ChosenPad(handle, part, index).takeIf { index in part.pads.indices }
    }

/** Makes the pad what [change] says, as one step that can be undone. */
internal fun BoardChoice.changePad(chosen: ChosenPad, change: Pad.() -> Pad) {
    val pads = chosen.part.pads.mapIndexed { i, pad -> if (i == chosen.index) pad.change() else pad }
    if (pads != chosen.part.pads) edit(ChangeItems(mapOf(ItemKey(chosen.handle) to chosen.part.copy(pads = pads)), "Change a pad"))
}

/** This pad with every copper shape as [change] makes it. */
internal fun Pad.shaped(change: PadShape.() -> PadShape): Pad =
    copy(stack = stack.copy(shapes = stack.shapes.mapValues { it.value.change() }))

/** This pad with that [kind] of shape. A round one is as wide as it was. */
internal fun Pad.withKind(kind: PadShape.Kind): Pad =
    shaped { copy(kind = kind, size = if (kind == PadShape.Kind.CIRCLE) Point(size.x, size.x) else size) }

/** This pad on [sides] of the board. One that goes through gets a hole of half its size where it had none. */
internal fun Pad.on(sides: PadSides): Pad {
    if (sides == PadSides.of(this)) return this
    if (sides != PadSides.THROUGH) {
        val own = if (sides == PadSides.FRONT) LayerSet.FRONT_BOARD_TECHNICAL else LayerSet.BACK_BOARD_TECHNICAL
        val covers = own - LayerSet.SILK - Layer.FRONT_ADHESIVE - Layer.BACK_ADHESIVE
        val copper = if (sides == PadSides.FRONT) Layer.FRONT_COPPER else Layer.BACK_COPPER
        return copy(kind = Pad.Kind.SURFACE, layers = covers + copper, stack = stack.copy(drill = null))
    }
    val hole = stack.shapes.values.minOf { minOf(it.size.x, it.size.y) } / 2
    return copy(
        kind = Pad.Kind.PLATED_HOLE,
        layers = LayerSet.ALL_COPPER + Layer.FRONT_MASK + Layer.BACK_MASK,
        stack = stack.copy(drill = Drill(Point(hole, hole))),
    )
}

/** What the one pad is that is [chosen], and which net it is on. */
@Composable
internal fun PadPanel(chosen: ChosenPad, open: OpenBoard, choice: BoardChoice, onFootprint: () -> Unit) =
    PropertyRows(column = remember { LabelColumn(NAMES) }) {
        val pad = chosen.pad
        val shape = pad.stack.shapes.values.first()
        fun change(change: Pad.() -> Pad) = choice.changePad(chosen, change)
        if (pad.kind == Pad.Kind.HOLE) {
            HoleRow(pad) { change { drilled(it) } }
            Button("Open footprint", onFootprint, Modifier.fillMaxWidth())
            return@PropertyRows
        }
        PropertyRow("Net") { NetField(open, pad.net) { change { copy(net = it) } } }
        PropertyRow("Shape") {
            PadShapeChoice(shape) { kind -> change { withKind(kind) } }
        }
        PropertyRow("Size") {
            LengthField(shape.size.x, "Size across") {
                change { shaped { copy(size = Point(it, if (kind == PadShape.Kind.CIRCLE) it else size.y)) } }
            }
            if (shape.kind != PadShape.Kind.CIRCLE) {
                LengthField(shape.size.y, "Size down") { change { shaped { copy(size = Point(size.x, it)) } } }
            }
        }
        HoleRow(pad) { change { drilled(it) } }
        PropertyRow("Sides") {
            PanelChoice(PadSides.entries.map { Choice(it, it.words) }, PadSides.of(pad), { sides -> change { on(sides) } })
        }
        PropertyRow("Mask gap") {
            val margin = pad.maskMargin ?: chosen.part.overrides.maskMargin ?: open.view.board.setup.maskExpansion
            NumberField(margin / FlatEye.BOARD_UNITS, {
                change { copy(maskMargin = (it * FlatEye.BOARD_UNITS).roundToInt()) }
            }, "Mask gap", Modifier.weight(1f), unit = Measure.Millimetres, step = STEP)
        }
        PropertyRow("In copper") {
            val join = when (shape.zoneJoin ?: chosen.part.overrides.zoneJoin) {
                ZoneJoin.SOLID -> ZoneJoin.SOLID
                ZoneJoin.NONE -> ZoneJoin.NONE
                else -> ZoneJoin.SPOKES
            }
            PanelChoice(
                listOf(Choice(ZoneJoin.SPOKES, "Spokes"), Choice(ZoneJoin.SOLID, "Solid"), Choice(ZoneJoin.NONE, "Apart")),
                join,
                { change { shaped { copy(zoneJoin = it) } } },
            )
        }
        SwitchRow("Teardrop", pad.teardrops.isOn, { change { copy(teardrops = teardrops.copy(isOn = it)) } })
        Button("Open footprint", onFootprint, Modifier.fillMaxWidth())
    }

/** A field for the net, by its name. */
@Composable
internal fun RowScope.NetField(open: OpenBoard, net: Int, onSet: (Int) -> Unit) {
    val nets = open.view.board.nets
    val all = remember(nets) {
        listOf(Option(Nets.NONE, "None")) + nets.table.handles.asList().filter { it != Nets.NONE }
            .map { Option(it, nets.name(it).removePrefix("/")) }.sortedWith { a, b -> compareNatural(a.name, b.name) }
    }
    SelectField(all, net, onSet, "Net", Modifier.weight(1f))
}

/** The four usual shapes, of which none is chosen where [shape] is another. */
@Composable
internal fun PadShapeChoice(shape: PadShape, onSet: (PadShape.Kind) -> Unit) = PanelChoice(
    SHAPES.map { (kind, name) -> Choice(kind, name) },
    shape.kind.takeIf { it in SHAPES },
    { if (it != null) onSet(it) },
)

/** A field for a place, which can be on either side of the middle. */
@Composable
internal fun RowScope.PlaceField(place: Int, name: String, onSet: (Int) -> Unit) = NumberField(
    place / FlatEye.BOARD_UNITS,
    { onSet((it * FlatEye.BOARD_UNITS).roundToInt()) },
    name,
    Modifier.weight(1f),
    unit = Measure.Millimetres,
    step = STEP,
)

@Composable
internal fun RowScope.LengthField(length: Int?, name: String, onSet: (Int) -> Unit) = NumberField(
    length?.div(FlatEye.BOARD_UNITS),
    { if (it > 0) onSet((it * FlatEye.BOARD_UNITS).roundToInt()) },
    name,
    Modifier.weight(1f),
    unit = Measure.Millimetres,
    step = STEP,
)

/** The names stand narrower than usual here, so that four shapes fit beside them. */
private val NAMES = 68.dp
private const val STEP = 0.05
private val SHAPES = linkedMapOf(
    PadShape.Kind.CIRCLE to "Round",
    PadShape.Kind.OVAL to "Oval",
    PadShape.Kind.RECTANGLE to "Rect",
    PadShape.Kind.ROUNDED_RECTANGLE to "Soft",
)
