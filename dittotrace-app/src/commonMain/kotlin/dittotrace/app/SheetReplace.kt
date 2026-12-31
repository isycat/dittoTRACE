package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.geometry.Box
import dittotrace.model.Outcome
import dittotrace.model.TextQuery
import dittotrace.model.UuidPath
import dittotrace.model.compareNatural
import dittotrace.painting.FlatEye
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Label
import dittotrace.schematic.Note
import dittotrace.schematic.Schematic
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.SchematicTexts
import dittotrace.schematic.Sheet
import dittotrace.schematic.SheetPlace
import dittotrace.schematic.Symbol
import dittotrace.schematic.TextBox
import dittotrace.schematic.TextTable
import dittotrace.schematic.body
import dittotrace.schematic.editing.FoundText
import dittotrace.schematic.editing.ReplaceTexts
import dittotrace.schematic.editing.SearchScope
import dittotrace.schematic.editing.TextSpot
import dittotrace.schematic.editing.find
import dittotrace.schematic.extent
import dittotrace.schematic.fieldExtent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a text on a sheet is. */
internal enum class WordKind(val one: String) { NAME("name"), VALUE("value"), TEXT("text") }

/** A [text] that was found, at one or more [places], on the sheets [on]. */
internal class FoundRow(val text: String, val places: List<FoundText>, val about: String)

/** Finds texts on the sheets of [document] and puts another in their place, in a panel of its own. */
internal class SheetReplace(private val document: DesignDocument) {
    var isOpen: Boolean by mutableStateOf(false)
        private set
    var wanted: String by mutableStateOf("")
    var new: String by mutableStateOf("")

    /** Which texts are looked through, or null for all. */
    var kind: WordKind? by mutableStateOf(null)
    var isOnAll: Boolean by mutableStateOf(true)

    /** What was found, one row for each text. */
    var rows: List<FoundRow> by mutableStateOf(emptyList())
        private set

    /** The texts whose rows are not ticked. */
    var left: Set<String> by mutableStateOf(emptySet())
        private set

    /** The row that was looked at last. */
    var row: String? by mutableStateOf(null)
        private set

    /** Where on each sheet something was found. */
    private var marks: Map<UuidPath, List<Mark>> by mutableStateOf(emptyMap())

    private class Mark(val text: String, val box: Box)

    private val taken get() = rows.filter { it.text !in left }

    /** At how many places something is replaced. */
    val count: Int get() = taken.sumOf { it.places.size }

    /** What was found, as the status text says it. */
    val status: String?
        get() {
            if (wanted.isEmpty()) return null
            val places = rows.sumOf { it.places.size }
            if (places == 0) return "Nothing found"
            return "$places found on ${many(marks.keys.size, "sheet")}"
        }

    fun open() {
        isOpen = true
    }

    fun close() {
        isOpen = false
        rows = emptyList()
        marks = emptyMap()
    }

    fun turn(text: String, isTaken: Boolean) {
        left = if (isTaken) left - text else left + text
    }

    /** The boxes around what is replaced on the sheet at [path], and whether each is in the row that is looked at. */
    fun marksOn(path: UuidPath): List<Pair<Box, Boolean>> =
        marks[path].orEmpty().filter { it.text !in left }.map { it.box to (it.text == row) }

    /** Looks for what is wanted in [schematic], as long as the panel is open. */
    suspend fun look(schematic: Schematic) {
        val sheet = document.sheets.shown?.view?.path?.takeIf { !isOnAll }
        val query = TextQuery(wanted)
        val kind = kind
        val (new, boxes) = withContext(Dispatchers.Default) {
            val found = if (query.text.isEmpty()) emptyList() else schematic.find(query, SearchScope(sheet, findsHiddenFields = false))
            val texts = found.mapNotNull { one -> schematic.kindOf(one)?.takeIf { kind == null || it == kind }?.let { one to it } }
            schematic.rowsOf(texts) to schematic.marksOf(texts.map { it.first })
        }
        rows = new
        marks = boxes
    }

    /** Shows the first place of the row [text]. */
    fun show(text: String) {
        row = text
        val (path, mark) = marks.firstNotNullOfOrNull { (path, all) -> all.find { it.text == text }?.let { path to it } } ?: return
        val sheets = document.sheets
        sheets.path = path
        val middle = mark.box.center
        val scale = minOf(sheets[path].eye?.scale ?: CLOSE, CLOSE)
        sheets[path].eye = FlatEye(middle.x / FlatEye.SHEET_UNITS, middle.y / FlatEye.SHEET_UNITS, scale, units = FlatEye.SHEET_UNITS)
    }

    /** Puts the new text in the ticked places, as one step that can be undone. */
    fun replace() {
        val schematic = document.project.loadSchematic() ?: return
        val choice = document.sheetTools.choice
        when (val outcome = ReplaceTexts(TextQuery(wanted), new, taken.flatMap { it.places }).applyTo(schematic)) {
            is Outcome.Refused -> choice.refusal = outcome.reason

            is Outcome.Done -> {
                choice.keep("Replace", outcome.design)
                close()
            }
        }
    }

    private fun Schematic.marksOf(found: List<FoundText>): Map<UuidPath, List<Mark>> {
        val sheets = found.groupBy { it.place }
        val texts = document.sheets.shown?.view?.texts ?: return emptyMap()
        return sheets.mapNotNull { (path, own) ->
            val place = hierarchy[path] ?: return@mapNotNull null
            path to own.mapNotNull { one -> texts.boxOf(files[one.file]?.items?.find(one.handle), one, place)?.let { Mark(one.text, it) } }
        }.toMap()
    }

    private companion object {
        const val CLOSE = 0.12
    }
}

/** What [found] is, or null for what is not replaced: the names of parts, footprints and files. */
private fun Schematic.kindOf(found: FoundText): WordKind? {
    val spot = found.spot ?: return null
    val item = files[found.file]?.items?.find(found.handle)
    if (spot.kind == TextSpot.Kind.SHEET_PIN || (item is Label && spot.kind == TextSpot.Kind.TEXT)) return WordKind.NAME
    val field = when (item) {
        is Symbol -> item.fields.getOrNull(spot.index)
        is Sheet -> item.fields.getOrNull(spot.index)
        else -> null
    }
    return when (field?.kind) {
        FieldKind.REFERENCE, FieldKind.SHEET_FILE, FieldKind.FOOTPRINT, FieldKind.DATASHEET -> null
        FieldKind.SHEET_NAME -> WordKind.NAME
        FieldKind.VALUE -> if (item?.words != null) WordKind.NAME else WordKind.VALUE
        else -> WordKind.TEXT
    }
}

/** One row for each text of [found]. A sheet that is part of the design more than once is replaced on once. */
private fun Schematic.rowsOf(found: List<Pair<FoundText, WordKind>>): List<FoundRow> = found.groupBy { it.first.text }.map { (text, all) ->
    val places = all.distinctBy { (one, _) -> Triple(one.file, one.handle, one.spot) }
    val kinds = WordKind.entries.mapNotNull { kind -> places.count { it.second == kind }.takeIf { it > 0 }?.let { many(it, kind.one) } }
    val sheets = all.map { it.first.place }.distinct()
    val where = sheets.singleOrNull()?.let { hierarchy[it]?.name } ?: many(sheets.size, "sheet")
    FoundRow(text, places.map { it.first }, "${kinds.joinToString(", ")} on $where")
}.sortedWith { a, b -> compareNatural(a.text, b.text) }

/** Around the text of [item] that was [found] at [place], or around all of it where the text has no box of its own. */
private fun SchematicTexts.boxOf(item: SchematicItem?, found: FoundText, place: SheetPlace): Box? {
    val index = found.spot?.index ?: return null
    return when {
        item is Symbol -> item.fields.getOrNull(index)?.let { fieldExtent(it, found.text, item.orientation) }

        item is Sheet && found.spot?.kind == TextSpot.Kind.FIELD -> item.fields.getOrNull(index)?.let { fieldExtent(it, found.text) }

        item is Sheet -> item.pins.getOrNull(index)?.let { extent(it, symbols.schematic.settings.style) }

        item is Label -> body(item, place)

        item is Note -> extent(item, place)

        item is TextBox -> item.box.run { Box.ofCorners(start, end) }

        item is TextTable -> item.cells.getOrNull(index)?.box?.run { Box.ofCorners(start, end) }

        else -> null
    }?.takeIf { !it.isEmpty }
}
