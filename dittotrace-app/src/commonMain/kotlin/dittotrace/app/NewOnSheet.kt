package dittotrace.app

import dittotrace.drawing.Figure
import dittotrace.drawing.Graphic
import dittotrace.drawing.StyledText
import dittotrace.drawing.TextFormat
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Command
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.schematic.Drawing
import dittotrace.schematic.Field
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Label
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.Line
import dittotrace.schematic.NoConnect
import dittotrace.schematic.Note
import dittotrace.schematic.Schematic
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.Sheet
import dittotrace.schematic.SheetFile
import dittotrace.schematic.SheetInstance
import dittotrace.schematic.SheetPin
import dittotrace.schematic.SheetSide
import dittotrace.schematic.Spin
import dittotrace.schematic.Symbol
import dittotrace.schematic.SymbolOrientation
import dittotrace.schematic.TextBox
import dittotrace.schematic.TextBoxContent
import dittotrace.schematic.editing.AddItems
import dittotrace.schematic.editing.ChangeItems
import dittotrace.schematic.editing.DrawWire
import dittotrace.schematic.editing.PlaceFields
import dittotrace.schematic.editing.SheetDraft
import dittotrace.schematic.editing.labelsWithoutPin
import dittotrace.schematic.editing.withNumbersForNew
import dittotrace.schematic.pinsOf
import kotlin.math.abs

/** A schematic with something new on it, or why there is none. */
internal class Added(val schematic: Schematic?, val refusal: String? = null)

/** Makes new things for the sheet in the file at [path] of [schematic]. */
internal class NewOnSheet(private val schematic: Schematic, private val path: String) {
    private val file = schematic.files.getValue(path)

    /** Something new of [kind] at [points], called [name] where it has a name. */
    fun put(kind: SheetKind, points: List<Point>, name: String): Added = when (kind) {
        SheetKind.PART -> Added(null)
        SheetKind.WIRE -> done(DrawWire(path, points, Uuid.random()))
        SheetKind.BUS -> done(DrawWire(path, points, Uuid.random(), Line.Kind.BUS))
        SheetKind.NAME -> add(label(Label.Kind.LOCAL, name, points[0]))
        SheetKind.NAME_EVERYWHERE -> add(label(Label.Kind.GLOBAL, name, points[0]))
        SheetKind.NAME_ABOVE -> add(label(Label.Kind.HIERARCHICAL, name, points[0]))
        SheetKind.POWER -> symbol(file.symbols.values.find { it.isPower && it.value == name } ?: PowerSymbols.of(name), points[0])
        SheetKind.SHEET -> sheet(Box.ofCorners(points[0], points[1]))
        SheetKind.SHEET_PIN -> sheetPin(points[0])
        SheetKind.NOT_CONNECTED -> add(NoConnect(Uuid.random(), points[0]))
        SheetKind.DRAWING -> add(points.zipWithNext { from, to -> Line(Uuid.random(), Line.Kind.NOTE, from, to) })
        SheetKind.RECTANGLE -> add(drawn(Figure.Rectangle(points[0], points[1])))
        SheetKind.CIRCLE -> add(drawn(Figure.Circle(points[0], points[1])))
        SheetKind.TEXT -> add(Note(Uuid.random(), StyledText("Text", Spin.RIGHT.applyTo(PLAIN)), points[0]))
        SheetKind.TEXT_BOX -> add(TextBox(Uuid.random(), boxed("Text", points[0], points[1])))
        SheetKind.TABLE -> add(newTable(points[0], PLAIN))
    }

    /** The symbol of [library] at [at], with its texts beside it and a number of its own. */
    fun symbol(library: LibrarySymbol, at: Point, turned: SymbolOrientation = SymbolOrientation.TURN_0, footprint: String? = null): Added {
        val draft = SheetDraft(file, Uuid.random())
        val name = draft.keep(library)
        val plain = Symbol(
            id = Uuid.random(),
            source = library.id,
            localName = name.takeIf { it != "${library.id}" },
            at = at,
            orientation = turned,
            attributes = library.attributes,
            areFieldsAutoplaced = true,
        )
        val fields = library.fields.map { field ->
            val placed = field.copy(at = plain.placed(field.at))
            // What a part is mounted on is shown by the eye.
            if (field.kind == FieldKind.FOOTPRINT) placed.withText(footprint ?: field.text).copy(isVisible = false) else placed
        }
        val symbol = plain.copy(fields = fields, pins = plain.pinsOf(library) { Uuid.random() }.map { it.second })
        val added = AddItems(path, listOf(symbol), Uuid.random()).applyTo(schematic.withFile(path, draft.done()))
        if (added !is Outcome.Done) return Added(null, (added as? Outcome.Refused)?.reason)
        val numbered = added.design.withNumbersForNew(path, symbol.id).schematic
        val handle = numbered.files.getValue(path).handleOf(symbol.id) ?: return Added(numbered)
        return Added((PlaceFields(path, setOf(handle), Uuid.random()).applyTo(numbered) as? Outcome.Done)?.design ?: numbered)
    }

    private fun drawn(figure: Figure) = Drawing(Uuid.random(), Graphic(figure))

    private fun label(kind: Label.Kind, name: String, at: Point): Label =
        Label(Uuid.random(), kind, StyledText(name, Spin.RIGHT.applyTo(PLAIN)), at)

    /** A sheet symbol around [box], with an empty sheet of its own. */
    private fun sheet(box: Box): Added {
        if (box.width < LEAST_SHEET || box.height < LEAST_SHEET) return Added(null, "Too small for a sheet")
        val number = generateSequence(2) { it + 1 }.first { pathOf(it) !in schematic.files }
        val at = Point(box.left, box.top)
        val fields = listOf(
            FieldKind.SHEET_NAME to "Sheet $number",
            FieldKind.SHEET_FILE to pathOf(number).substringAfterLast('/'),
        ).map { (kind, text) ->
            Field(kind, kind.fixedName.orEmpty(), StyledText(text, Spin.RIGHT.applyTo(PLAIN)), at, isVisible = kind == FieldKind.SHEET_NAME)
        }
        val size = Point(box.width.toInt(), box.height.toInt())
        val sheet = Sheet(Uuid.random(), at, size, fields, areFieldsAutoplaced = true, instances = newPages())
        val files = schematic.withFiles(schematic.files + (pathOf(number) to SheetFile(Uuid.random(), file.paper)))
        val added = (AddItems(path, listOf(sheet), Uuid.random()).applyTo(files) as? Outcome.Done)?.design ?: return Added(null)
        val handle = added.files.getValue(path).handleOf(sheet.id) ?: return Added(added)
        return Added((PlaceFields(path, setOf(handle), Uuid.random()).applyTo(added) as? Outcome.Done)?.design ?: added)
    }

    /** The next free pages, one for each place that shows the sheet around it. */
    private fun newPages(): List<SheetInstance> {
        val first = schematic.hierarchy.nextPage().toLong()
        val used = schematic.hierarchy.places.mapTo(HashSet()) { it.page }
        val free = generateSequence(first) { it + 1 }.map { "$it" }.filter { it !in used }.iterator()
        return schematic.hierarchy.showing(path).map { SheetInstance(it.path, free.next(), schematic.settings.project) }
    }

    private fun pathOf(number: Int): String {
        val folder = path.substringBeforeLast('/', "")
        return (if (folder.isEmpty()) "" else "$folder/") + "sheet-$number." + path.substringAfterLast('.')
    }

    /** A pin on the edge that is nearest of the sheet at [at]: for the first name in there that has none yet, or else a new one. */
    private fun sheetPin(at: Point): Added {
        var found: Pair<Int, Sheet>? = null
        file.items.forEach { handle, item -> if (item is Sheet && item.box.inflated(PITCH).contains(at)) found = handle to item }
        val (handle, sheet) = found ?: return Added(null, "Press on the edge of a sheet")
        val waiting = schematic.labelsWithoutPin(sheet, path).firstOrNull()
        val name = waiting?.text ?: freeName("PIN", sheet.pins.map { it.name })
        val side = sheet.box.run {
            listOf(
                SheetSide.LEFT to abs(at.x - left),
                SheetSide.RIGHT to abs(at.x - right),
                SheetSide.TOP to abs(at.y - top),
                SheetSide.BOTTOM to abs(at.y - bottom),
            ).minBy { it.second }.first
        }
        val pin = SheetPin(Uuid.random(), StyledText(name, side.spin.applyTo(PLAIN)), sheet.onEdge(at, side), side)
        return done(ChangeItems(path, mapOf(handle to sheet.copy(pins = sheet.pins + pin)), Uuid.random()))
    }

    private fun boxed(text: String, from: Point, to: Point): TextBoxContent {
        val box = Box.ofCorners(from, to)
        return newTextBox(text, Point(box.left, box.top), Point(box.right, box.bottom), PLAIN)
    }

    private fun add(vararg items: SchematicItem) = add(items.toList())

    private fun add(items: List<SchematicItem>) = done(AddItems(path, items, Uuid.random()))

    private fun done(command: Command<Schematic>): Added = when (val outcome = command.applyTo(schematic)) {
        is Outcome.Done -> Added(outcome.design)
        is Outcome.Refused -> Added(null, outcome.reason)
    }

    companion object {
        /** Texts are 1.27 mm high, as all that comes from libraries. */
        val PLAIN = TextFormat(Point(PITCH, PITCH))
        private const val LEAST_SHEET = 4 * PITCH
    }
}

/** What a power symbol calls the net that it is on. */
internal val LibrarySymbol.value: String get() = field(FieldKind.VALUE)?.text.orEmpty()

internal fun SheetFile.handleOf(id: Uuid): Int? {
    var found: Int? = null
    items.forEach { handle, item -> if (item.id == id) found = handle }
    return found
}

/** [stem] with the first number that makes a name which is not [taken]. */
internal fun freeName(stem: String, taken: Collection<String>): String =
    generateSequence(1) { it + 1 }.map { "$stem$it" }.first { it !in taken }
