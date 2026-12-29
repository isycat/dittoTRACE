package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.Barcode
import dittotrace.board.BoardItem
import dittotrace.board.BoardText
import dittotrace.board.ItemKey
import dittotrace.board.LayerItem
import dittotrace.board.editing.ChangeItems
import dittotrace.geometry.Angle
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.painting.copperLayers
import kotlin.math.roundToInt

/** What a text or a barcode on a board says, or null for anything else. */
internal val BoardItem.words: String?
    get() = when (this) {
        is BoardText -> content.text
        is Barcode -> text
        else -> null
    }

/** What this says as [words]. */
internal fun BoardItem.saying(words: String): BoardItem = when (this) {
    is BoardText -> copy(content = content.copy(text = words))
    is Barcode -> copy(text = words)
    else -> this
}

/** This text with letters as high as [height], whose width and strokes keep to that. */
internal fun BoardText.asHighAs(height: Int): BoardText {
    val format = content.format
    val scale = height.toDouble() / format.size.y.coerceAtLeast(1)
    val size = Point((format.size.x * scale).roundToInt(), height)
    return copy(content = content.copy(format = format.copy(size = size, thickness = (format.thickness * scale).roundToInt())))
}

/** This text or barcode on [layer]. It reads from the side that the layer is on. */
internal fun BoardItem.movedTo(layer: Layer): BoardItem = when (this) {
    is BoardText -> copy(layer = layer, content = content.copy(format = content.format.copy(isMirrored = layer in BACK)))
    is Barcode -> copy(layer = layer)
    else -> this
}

/** The one thing with words that is chosen, or null. */
internal fun DesignDocument.chosenWords(): BoardItem? =
    openBoard?.view?.board?.items?.let { items -> tools.choice.items.singleOrNull()?.let(items::find) }?.takeIf { it.words != null }

/** What the chosen [item] says and how it looks. An empty text is refused, as it couldn't be found again. */
@Composable
internal fun WordsPanel(item: BoardItem, document: DesignDocument) = PropertyRows {
    val choice = document.tools.choice
    fun change(name: String, new: BoardItem) = choice.items.forEach { choice.edit(ChangeItems(mapOf(ItemKey(it) to new), name)) }
    val focus = remember { FocusRequester() }
    PropertyRow("Text") {
        Field(
            item.words.orEmpty(),
            { words -> if (words.isNotBlank()) change("Change text", item.saying(words)) },
            "Text",
            Modifier.weight(1f).focusRequester(focus),
            selection = { TextRange(0, it.length) },
        )
    }
    if (item is BoardText) {
        PropertyRow("Height") {
            RuleLength("Height", item.content.format.size.y, null) { change("Change height", item.asHighAs(it)) }
        }
        PropertyRow("Turn") {
            NumberField(
                item.content.format.angle.degrees,
                { change("Turn", item.copy(content = item.content.copy(format = item.content.format.copy(angle = Angle(it))))) },
                "Turn",
                Modifier.weight(1f),
                Measure.Degrees,
            )
        }
    }
    if (item is Barcode) {
        PropertyRow("Type") {
            SelectField(BARCODES, item.kind, { change("Change type", item.ofKind(it)) }, "Type", Modifier.weight(1f))
        }
        if (item.kind.isOfBars) {
            LengthsRow(
                "Size",
                WIDE_AND_HIGH,
                length(item.size.x) { change("Change size", item.copy(size = Point(it, item.size.y))) },
                length(item.size.y) { change("Change size", item.copy(size = Point(item.size.x, it))) },
            )
        } else {
            PropertyRow("Size") { RuleLength("Size", item.size.x, null) { change("Change size", item.copy(size = Point(it, it))) } }
        }
        SwitchRow("Text below", item.showsText, { change("Text below", item.copy(showsText = it)) })
        PropertyRow("Turn") {
            NumberField(item.angle.degrees, { change("Turn", item.copy(angle = Angle(it))) }, "Turn", Modifier.weight(1f), Measure.Degrees)
        }
    }
    if (item is LayerItem) OnLayer(item.layer, document) { change("Change layer", item.movedTo(it)) }
    SwitchRow("Locked", item.isLocked, { document.tools.edits.lock(it) })
    // What was just put on the board is typed at once.
    if (item.id == document.tools.newText) {
        LaunchedEffect(Unit) {
            focus.requestFocus()
            document.tools.newText = null
        }
    }
}

/** Which layer something that is drawn on the board of [document] is on: a usual one, one of the [others], or what it is on [now]. */
@Composable
internal fun OnLayer(now: Layer, document: DesignDocument, others: List<Layer> = emptyList(), onSet: (Layer) -> Unit) =
    PropertyRow("Layer") {
        val count = document.openBoard?.view?.board?.layers?.copperCount ?: 2
        SelectField(layersFor(now, count, others), now, onSet, "Layer", Modifier.weight(1f))
    }

private fun layersFor(now: Layer, copper: Int, others: List<Layer>): List<Option<Layer>> {
    val print = listOf(Layer.FRONT_SILK, Layer.BACK_SILK, Layer.FRONT_MASK, Layer.BACK_MASK)
    val layers = print + copperLayers(copper) + Layer.DRAWINGS + others
    return (if (now in layers) layers else layers + now).map { Option(it, nameOf(it)) }
}

private val BACK =
    setOf(Layer.BACK_COPPER, Layer.BACK_SILK, Layer.BACK_MASK, Layer.BACK_PASTE, Layer.BACK_FABRICATION, Layer.BACK_COURTYARD)

private val BARCODES = listOf(
    Option(Barcode.Kind.QR, "QR code"),
    Option(Barcode.Kind.MICRO_QR, "Micro QR code"),
    Option(Barcode.Kind.DATA_MATRIX, "Data Matrix"),
    Option(Barcode.Kind.CODE_128, "Code 128"),
    Option(Barcode.Kind.CODE_39, "Code 39"),
)

/** Whether it is made of bars side by side, and not a square. */
private val Barcode.Kind.isOfBars: Boolean get() = this == Barcode.Kind.CODE_39 || this == Barcode.Kind.CODE_128

/** This as another [kind], with sides that suit it. */
private fun Barcode.ofKind(kind: Barcode.Kind): Barcode = when {
    kind.isOfBars == this.kind.isOfBars -> copy(kind = kind)
    kind.isOfBars -> copy(kind = kind, size = Point(size.x * BAR_WIDTH, size.y))
    else -> copy(kind = kind, size = Point(size.y, size.y))
}

/** How much wider than high a code of bars is at first. */
private const val BAR_WIDTH = 3
