package dittotrace.app

import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.model.compareNatural
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Group
import dittotrace.schematic.Label
import dittotrace.schematic.Line
import dittotrace.schematic.NoConnect
import dittotrace.schematic.Note
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.Sheet
import dittotrace.schematic.SheetPin
import dittotrace.schematic.Symbol
import dittotrace.schematic.SymbolOrientation
import dittotrace.schematic.TextBox
import dittotrace.schematic.editing.AddSheetPins
import dittotrace.schematic.editing.AlignItems
import dittotrace.schematic.editing.AlignToGrid
import dittotrace.schematic.editing.Alignment
import dittotrace.schematic.editing.BreakWires
import dittotrace.schematic.editing.ChangeItems
import dittotrace.schematic.editing.ChangeTextKind
import dittotrace.schematic.editing.DeleteItems
import dittotrace.schematic.editing.Grid
import dittotrace.schematic.editing.GroupItems
import dittotrace.schematic.editing.ItemOnSheet
import dittotrace.schematic.editing.ItemTrait
import dittotrace.schematic.editing.MoveItems
import dittotrace.schematic.editing.NumberingResult
import dittotrace.schematic.editing.OldNumbers
import dittotrace.schematic.editing.PlaceFields
import dittotrace.schematic.editing.TextKind
import dittotrace.schematic.editing.TurnItems
import dittotrace.schematic.editing.UngroupItems
import dittotrace.schematic.editing.alike
import dittotrace.schematic.editing.traitsOf
import dittotrace.schematic.editing.withNumbers
import dittotrace.schematic.renamed
import dittotrace.schematic.Line as SheetLine

/** The names and texts on the sheets of a design. */
internal class SheetNames(private val document: DesignDocument, private val choice: SheetChoice) {
    private val items get() = choice.items
    private val open get() = choice.sheet

    /** The labels among what is chosen. */
    val labels: List<Label> get() = choice.chosen.filterIsInstance<Label>()

    /** Makes other labels or texts of those that are chosen. */
    fun change(to: TextKind) = choice.edit("Change the name") { ChangeTextKind(it, items, to, Uuid.random(), Grid(Point(PITCH, PITCH))) }

    /** Numbers the parts that have no number yet, or all of them [again]. */
    fun number(again: Boolean) {
        val schematic = document.project.loadSchematic() ?: return
        when (val result = schematic.withNumbers(old = if (again) OldNumbers.REPLACE else OldNumbers.KEEP)) {
            is NumberingResult.Done -> choice.keep("Number the parts", result.schematic)
            is NumberingResult.SameSuffix -> choice.refusal = "${result.first.name} and ${result.second.name} give parts the same names"
        }
    }

    /** The one thing that is chosen, or null. */
    val chosen: SchematicItem? get() = choice.chosen.singleOrNull()

    /** The nets for power that symbols of the design are for, and those that are usual. */
    fun powerNets(): List<String> {
        val files = open?.view?.schematic?.files?.values.orEmpty()
        val own = files.flatMap { file -> file.items.items.filterIsInstance<Symbol>().filter { file.librarySymbol(it)?.isPower == true } }
        return (own.mapNotNull { it.words } + PowerSymbols.USUAL).distinct().sortedWith(::compareNatural)
    }

    /** What the one thing with words that is chosen says, or null. */
    val words: String? get() = chosen?.words

    /** What the one thing that is chosen is. */
    val said: String get() = chosen.said

    /** Writes [text] in the place of [words]. */
    fun write(text: String) {
        if (text.isBlank()) return
        val name = if (chosen is Note) "Change text" else "Change name"
        choice.edit(name) { path ->
            ChangeItems(path, items.mapNotNull { handle -> choice.find(handle)?.let { handle to it.saying(text) } }.toMap(), Uuid.random())
        }
    }

    /** The pins of the sheet that is chosen. */
    val sheetPins: List<SheetPin> get() = (chosen as? Sheet)?.pins.orEmpty()

    /** Calls the [pin] of the chosen sheet [name]. */
    fun namePin(pin: SheetPin, name: String) {
        if (name.isBlank() || name == pin.name) return
        changePins("Change name") { pins ->
            pins.map {
                if (it.id ==
                    pin.id
                ) {
                    it.copy(content = it.content.copy(text = name.trim()))
                } else {
                    it
                }
            }
        }
    }

    /** Takes [pin] off the chosen sheet. */
    fun removePin(pin: SheetPin) = changePins("Delete a pin") { pins -> pins.filter { it.id != pin.id } }

    private fun changePins(name: String, change: (List<SheetPin>) -> List<SheetPin>) {
        val handle = items.singleOrNull() ?: return
        val sheet = chosen as? Sheet ?: return
        choice.edit(name) { ChangeItems(it, mapOf(handle to sheet.copy(pins = change(sheet.pins))), Uuid.random()) }
    }

    /** What a new name at [at] says: that of the net there, or else one that is not on the sheet. */
    fun nameFor(at: Point): String {
        val all = open?.view?.file?.items?.items.orEmpty()
        val own = choice.found(at, 1).flatMap { document.sheets.netsOf(it) }.firstOrNull {
            !it.startsWith("Net-") &&
                !it.startsWith("unconnected-")
        }
        return own?.substringAfterLast('/') ?: freeName("NET", all.filterIsInstance<Label>().map { it.text })
    }
}

/** What something on a sheet says or is called, or null for what has no words of its own. A part has a panel instead. */
internal val SchematicItem.words: String? get() = when (this) {
    is Label -> text
    is Note -> content.text
    is TextBox -> box.content.text
    is Sheet -> name
    is Symbol -> fields.find { it.kind == FieldKind.VALUE }?.text?.takeIf {
        fields.any {
            it.kind == FieldKind.REFERENCE &&
                it.text.startsWith('#')
        }
    }
    else -> null
}

/** What something on a sheet is called, a name or text by what it says. */
internal val SchematicItem?.said: String
    get() = when (this) {
        is Label, is Sheet -> words.orEmpty()
        is Symbol -> words ?: "Part"
        is SheetLine -> if (kind == SheetLine.Kind.WIRE) {
            "Wire"
        } else if (kind == SheetLine.Kind.BUS) {
            "Bus"
        } else {
            "Line"
        }
        is NoConnect -> "Not-connected mark"
        is Note, is TextBox -> "Text"
        else -> "1 thing"
    }

private fun SchematicItem.saying(text: String): SchematicItem = when (this) {
    is Label -> copy(content = content.copy(text = text))
    is Note -> copy(content = content.copy(text = text))
    is TextBox -> copy(box = box.copy(content = box.content.copy(text = text)))
    is Sheet -> copy(fields = fields.map { if (it.kind == FieldKind.SHEET_NAME) it.withText(text) else it })
    is Symbol -> copy(fields = fields.map { if (it.kind == FieldKind.VALUE) it.withText(text) else it })
    else -> this
}
