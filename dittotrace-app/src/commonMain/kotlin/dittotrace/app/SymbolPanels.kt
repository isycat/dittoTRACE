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
import dittotrace.model.compareNatural
import dittotrace.painting.FlatEye
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibraryItem
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.LibraryText
import dittotrace.schematic.PinDirection
import dittotrace.schematic.PinShape
import dittotrace.schematic.PinType
import dittotrace.schematic.editing.withUnits
import kotlin.math.roundToInt

/** This with the pin at [index] called as its row says it: its number, then its name. */
internal fun LibrarySymbol.withPin(index: Int, row: String): LibrarySymbol {
    val pin = items[index] as? LibraryPin ?: return this
    val (number, name) = row.trim().split(' ', limit = 2).let { it.first() to it.getOrElse(1) { "" }.trim() }
    if (number.isEmpty()) return this
    return copy(items = items.toMutableList().also { it[index] = pin.copy(number = number, name = name) })
}

/** What a row says of [pin]: its type, and its unit where there are several. */
private fun LibrarySymbol.detailOf(pin: LibraryPin): String =
    if (unitCount > 1 && pin.unit > 0) "${nameOf(pin.unit)}, ${pin.type.words}" else pin.type.words

/** The pins of the part, by their numbers. */
@Composable
internal fun PinList(document: PartDocument) {
    var search by remember { mutableStateOf("") }
    val tools = document.tools
    val symbol = document.symbol
    val words = search.trim()
    val pins = remember(symbol, words) {
        symbol.items.withIndex().mapNotNull { (index, item) -> (item as? LibraryPin)?.let { index to it } }
            .filter { (_, pin) -> pin.name.contains(words, ignoreCase = true) || pin.number.contains(words, ignoreCase = true) }
            .sortedWith { (_, a), (_, b) -> compareNatural(a.number, b.number) }
    }
    SearchField(search, { search = it }, "Filter pins")
    Tree(
        pins.map { (index, pin) -> TreeItem(index, "${pin.number}  ${pin.name}", detail = symbol.detailOf(pin)) },
        tools.chosen,
        { chosen ->
            chosen.firstOrNull()?.let { symbol.items[it].unit }?.takeIf { it > 0 }?.let { tools.unit = it }
            tools.chosen = chosen
        },
        Modifier.heightIn(max = LONGEST),
        ordered = false,
        lazy = rememberLazyListState(),
        menu = { tools.menus.onChosen() },
        onRename = { index, text -> document.change("Change name", symbol.withPin(index, text)) },
        letters = false,
    )
}

/** All about the [pins] that are chosen. What is changed here changes for all of them, and a field says so where they differ. */
@Composable
internal fun PinRows(pins: List<LibraryPin>, tools: SymbolTools) = PropertyRows {
    fun set(name: String, change: LibraryPin.() -> LibraryPin) = tools.edit(name) { if (it is LibraryPin) it.change() else it }

    fun <T> same(of: (LibraryPin) -> T): T? = pins.map(of).distinct().singleOrNull()
    pins.singleOrNull()?.let { pin ->
        PropertyRow("Name") { Field(pin.name, { set("Change name") { copy(name = it.trim()) } }, "Name", Modifier.weight(1f)) }
        PropertyRow("Number") { Field(pin.number, { set("Change number") { copy(number = it.trim()) } }, "Number", Modifier.weight(1f)) }
    }
    PropertyRow("Type") {
        val types = PinType.entries.map { Option(it, it.words) }
        SelectField(types, same { it.type }, { set("Change type") { copy(type = it) } }, "Type", Modifier.weight(1f), MIXED)
    }
    PropertyRow("Shape") {
        val shapes = PinShape.entries.map { Option(it, it.words) }
        SelectField(shapes, same { it.shape }, { set("Change shape") { copy(shape = it) } }, "Shape", Modifier.weight(1f), MIXED)
    }
    PropertyRow("Length") {
        NumberField(
            same { it.length }?.let { it / FlatEye.SHEET_UNITS },
            { set("Change length") { copy(length = (it * FlatEye.SHEET_UNITS).roundToInt()) } },
            "Length",
            Modifier.weight(1f),
            Measure.Millimetres,
            limits = Limits(0.0, LONGEST_PIN),
            step = PITCH / FlatEye.SHEET_UNITS,
        )
    }
    // The four words need the whole width.
    PropertyRow("Points") {}
    SegmentedChoice(WAYS, same { it.direction }, { way ->
        if (way != null) set("Turn") { copy(direction = way) }
    }, Modifier.fillMaxWidth(), fill = true)
    SwitchRow("Hidden", same { !it.isVisible }, { set("Hidden") { copy(isVisible = !it) } })
}

/** What the [text] that is chosen says. */
@Composable
internal fun TextRows(text: LibraryText, tools: SymbolTools) = PropertyRows {
    fun write(item: LibraryItem, words: String) = if (item is LibraryText) item.copy(content = item.content.copy(text = words)) else item
    PropertyRow("Text") {
        Field(text.content.text, { new -> if (new.isNotBlank()) tools.edit("Change text") { write(it, new) } }, "Text", Modifier.weight(1f))
    }
}

/** What the part is called, where it is kept, and what it is mounted on. */
@Composable
internal fun PartRows(document: PartDocument) = PropertyRows {
    val symbol = document.symbol
    val tools = document.tools
    PropertyRow("Name") {
        Field(symbol.name, { new ->
            val name = new.trim()
            if (name.isNotEmpty()) document.change("Change name", symbol.copy(id = symbol.id.copy(name = name)).with(FieldKind.VALUE, name))
        }, "Name", Modifier.weight(1f))
    }
    PropertyRow("Letter") {
        val letter = symbol.field(FieldKind.REFERENCE)?.text.orEmpty()
        Field(letter, { document.change("Change letter", symbol.with(FieldKind.REFERENCE, it.trim())) }, "Letter", Modifier.weight(1f))
    }
    LibraryRow(document)
    PropertyRow("Units") {
        NumberField(symbol.unitCount.toDouble(), {
            document.change("Change units", symbol.withNumberedUnits(it.roundToInt()))
        }, "Units", Modifier.weight(1f), limits = Limits(1.0, MOST_UNITS), steppers = true)
    }
    if (symbol.unitCount > 1) {
        PropertyRow("Unit shown") {
            SelectField((1..symbol.unitCount).map { Option(it, nameOf(it)) }, tools.unit, {
                tools.unit = it
                tools.chosen = emptySet()
            }, "Unit shown", Modifier.weight(1f))
        }
    }
    PropertyRow("Footprint") {
        FootprintField(symbol.usualFootprint.orEmpty(), {
            document.change("Change footprint", symbol.with(FieldKind.FOOTPRINT, it))
        }, document.design.shelf, Modifier.weight(1f))
    }
    PropertyRow("Description") {
        val words = symbol.field(FieldKind.DESCRIPTION)?.text.orEmpty()
        Field(words, {
            document.change("Change description", symbol.with(FieldKind.DESCRIPTION, it.trim()))
        }, "Description", Modifier.weight(1f))
    }
    PropertyRow("Keywords") {
        Field(symbol.keywords, {
            document.change("Change keywords", symbol.copy(keywords = it.trim()))
        }, "Keywords", Modifier.weight(1f))
    }
    PropertyRow("Datasheet") {
        val link = symbol.field(FieldKind.DATASHEET)?.text.orEmpty()
        Field(link, { document.change("Change datasheet", symbol.with(FieldKind.DATASHEET, it.trim())) }, "Datasheet", Modifier.weight(1f))
    }
}

/** Where the part is kept. */
@Composable
internal fun LibraryRow(document: PartDocument) = PropertyRow("Library") {
    SelectField(homesOf(document).map { Option(it, it.name) }, document.home, document::move, "Library", Modifier.weight(1f))
}

/** The libraries that a part can be saved in: all but that of the app. */
private fun homesOf(document: PartDocument): List<PartHome> = (document.design.homes() + document.home).distinct()

/** A unit by its letter, as schematics name it. */
private fun nameOf(unit: Int): String = if (unit <= LETTERS) "${'A' + unit - 1}" else "$unit"

private val PinType.words: String get() = when (this) {
    PinType.INPUT -> "Input"
    PinType.OUTPUT -> "Output"
    PinType.BIDIRECTIONAL -> "Both ways"
    PinType.TRI_STATE -> "Three states"
    PinType.PASSIVE -> "Passive"
    PinType.FREE -> "Free"
    PinType.UNSPECIFIED -> "Unspecified"
    PinType.POWER_INPUT -> "Power in"
    PinType.POWER_OUTPUT -> "Power out"
    PinType.OPEN_COLLECTOR -> "Open collector"
    PinType.OPEN_EMITTER -> "Open emitter"
    PinType.NO_CONNECT -> "Not connected"
}

private val PinShape.words: String get() = when (this) {
    PinShape.LINE -> "Line"
    PinShape.INVERTED -> "Inverted"
    PinShape.CLOCK -> "Clock"
    PinShape.INVERTED_CLOCK -> "Inverted clock"
    PinShape.INPUT_LOW -> "Input, low"
    PinShape.CLOCK_LOW -> "Clock, low"
    PinShape.OUTPUT_LOW -> "Output, low"
    PinShape.FALLING_EDGE_CLOCK -> "Clock, falling edge"
    PinShape.NON_LOGIC -> "Not logic"
}

private val WAYS = listOf<Choice<PinDirection?>>(
    Choice(PinDirection.LEFT, "Left"),
    Choice(PinDirection.UP, "Up"),
    Choice(PinDirection.RIGHT, "Right"),
    Choice(PinDirection.DOWN, "Down"),
)

private val LONGEST = 420.dp
private const val LONGEST_PIN = 50.8
private const val MOST_UNITS = 52.0
private const val LETTERS = 26
