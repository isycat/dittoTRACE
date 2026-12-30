package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.model.Severity
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import dittotrace.project.withAccepted
import dittotrace.schematic.BusEntry
import dittotrace.schematic.Label
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.Line
import dittotrace.schematic.PlacedSymbol
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.Sheet
import dittotrace.schematic.SheetFile
import dittotrace.schematic.Symbol
import dittotrace.schematic.checks.Check
import dittotrace.schematic.checks.CheckSettings
import dittotrace.schematic.checks.SchematicChecks
import dittotrace.schematic.checks.Violation
import dittotrace.schematic.files.checkSettings
import dittotrace.schematic.pinsOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What is wrong with the schematic of [document]. Every edit looks again, unless a person switched that off. */
internal class SheetProblems(private val document: DesignDocument) {
    private var libraries = document.shelf.known
    private var checks = SchematicChecks(ComputerClock, libraries)
    private val turn = Mutex()
    private var settings = CheckSettings()

    /** Whether problems are looked for. */
    var isOn: Boolean by mutableStateOf(true)

    /** All problems that are not accepted, errors first. */
    var found: List<Violation> by mutableStateOf(emptyList())
        private set

    /** The problem that is looked at, or null. */
    var chosen: Violation? by mutableStateOf(null)
        private set

    val errors: Int get() = found.count { isError(it) }

    fun isError(problem: Violation): Boolean = settings.severityOf(problem.check) == Severity.ERROR

    /** Looks at all of [open]. What costs time is kept for the next look. */
    suspend fun look(open: OpenSchematic) {
        val head = document.project.head
        val new = checkSettings(head.settings).copy(exclusions = head.accepted)
        val known = document.shelf.known
        val all = withContext(Dispatchers.Default) { turn.withLock { checksAgainst(known).let { open.check(it, new) } } }
        settings = new
        found = all.filter { !it.isExcluded }.sortedBy { if (new.severityOf(it.check) == Severity.ERROR) 0 else 1 }
        chosen = chosen?.let { last -> found.find { it.check == last.check && it.sheet == last.sheet && it.items == last.items } }
    }

    /** The checks, which begin anew where [known] are other libraries than before. */
    private fun checksAgainst(known: KnownParts): SchematicChecks {
        if (known !== libraries) {
            libraries = known
            checks = SchematicChecks(ComputerClock, known)
        }
        return checks
    }

    /** Goes to the place of [problem], or lets go of the one that was looked at. */
    fun choose(problem: Violation?) {
        chosen = problem ?: return
        val sheets = document.sheets
        sheets.path = problem.sheet
        val sight = sheets[problem.sheet]
        val scale = minOf(sight.eye?.scale ?: CLOSE, CLOSE)
        sight.eye = FlatEye(problem.at.x / FlatEye.SHEET_UNITS, problem.at.y / FlatEye.SHEET_UNITS, scale, units = FlatEye.SHEET_UNITS)
    }

    /** Keeps the project from telling the chosen problem again. */
    fun allow() {
        val problem = chosen ?: return
        val project = document.project
        document.change("Allow this one", project.withAccepted(project.head.accepted + problem.toExclusion()))
        found = found - problem
        chosen = null
    }

    /** Tells the project's checks of all problems again. */
    fun allowNone() = document.change("Allow none", document.project.withAccepted(emptyList()))

    /** Marks the pin of the chosen problem as one that stays free. */
    fun markUnused() {
        val problem = chosen ?: return
        val schematic = document.project.loadSchematic() ?: return
        val path = schematic.hierarchy[problem.sheet]?.file ?: return
        val made = NewOnSheet(schematic, path).put(SheetKind.NOT_CONNECTED, listOf(problem.at), "").schematic ?: return
        document.sheetTools.choice.keep(SheetKind.NOT_CONNECTED.title, made)
        found = found - problem
        chosen = null
    }

    /** Chooses the thing that has the id [item], or that the pin with it is of. */
    fun chooseItem(item: Uuid) {
        val sheet = document.sheets.shown?.view?.file ?: return
        sheet.items.forEach { handle, thing ->
            val isIt = thing.id == item ||
                (thing is Symbol && thing.pins.any { it.id == item }) ||
                (thing is Sheet && thing.pins.any { it.id == item })
            if (isIt) document.sheetTools.choice.choose(setOf(handle))
        }
    }

    private companion object {
        /** How many millimetres a pixel shows when a problem is gone to, at the most. */
        const val CLOSE = 0.12
    }
}

/** Something that a problem is about, as [words] call it, by its [id]. */
internal class Involved(val id: Uuid, val words: String, val pin: LibraryPin? = null)

/** What [problem] is about, as far as it is on its sheet. */
internal fun Schematic.involvedIn(problem: Violation): List<Involved> {
    val place = hierarchy[problem.sheet] ?: return emptyList()
    val file = fileAt(place) ?: return emptyList()
    val symbols = PlacedSymbols(this)
    return problem.items.flatMap { id ->
        file.items.items.mapNotNull { item ->
            when {
                item is Symbol -> file.involved(item, symbols.reference(PlacedSymbol(place, item), withUnit = false), id)
                item.id == id -> Involved(id, item.kindInWords())
                item is Sheet -> item.pins.find { it.id == id }?.let { Involved(id, "${item.name} pin ${it.name}") }
                else -> null
            }
        }
    }
}

/** The [symbol] called [name] or its pin, whichever has the [id], or null. */
private fun SheetFile.involved(symbol: Symbol, name: String, id: Uuid): Involved? {
    if (symbol.id == id) return Involved(id, if (name.startsWith('#')) symbol.words.orEmpty() else name)
    if (symbol.pins.none { it.id == id }) return null
    val pins = librarySymbol(symbol)?.let { library -> symbol.pinsOf(library) { Uuid.NIL } }.orEmpty()
    val pin = pins.find { it.second.id == id }?.first
    val pinName = pin?.name?.takeIf { it.isNotEmpty() && it != "~" && it != pin.number }?.let { ", $it" }.orEmpty()
    return Involved(id, "$name pin ${pin?.number.orEmpty()}$pinName", pin)
}

private fun SchematicItem.kindInWords(): String = when (this) {
    is Label -> text
    is Sheet -> name
    is Line -> if (kind == Line.Kind.BUS) "Bus" else "Wire"
    is BusEntry -> "Bus entry"
    else -> "Mark"
}

/** What is wrong, in a few words. */
internal val Check.words: String get() = CHECK_WORDS[this] ?: title

/** What stands at the place of [problem]. */
internal fun inPlace(problem: Violation, pin: LibraryPin?): String =
    if (problem.check == Check.PIN_NOT_CONNECTED && pin != null) "Pin ${pin.number} not connected" else problem.check.words

private val CHECK_WORDS = mapOf(
    Check.DUPLICATE_SHEET_NAME to "Two sheets with one name",
    Check.OFF_GRID to "Off the grid",
    Check.PIN_NOT_CONNECTED to "Pin not connected",
    Check.PIN_NOT_DRIVEN to "Input without a source",
    Check.POWER_NOT_DRIVEN to "Power without a source",
    Check.DUPLICATE_PINS to "One pin on two nets",
    Check.WIRED_HIDDEN_POWER to "Hidden power pin is wired",
    Check.PIN_CONFLICT_WARNING to "Pins that may not fit together",
    Check.PIN_CONFLICT to "Pins that don\u2019t fit together",
    Check.NOTED_WARNING to "Warning on the sheet",
    Check.NOTED_ERROR to "Error on the sheet",
    Check.SHEET_PIN_MISMATCH to "Pin of a sheet without its name inside",
    Check.NO_CONNECT_CONNECTED to "Marked as not connected, but connected",
    Check.NO_CONNECT_LOOSE to "No-connect mark without a pin",
    Check.LABEL_LOOSE to "Name not connected",
    Check.LABEL_OF_ONE_PIN to "Name used once",
    Check.SIMILAR_LABELS to "Names nearly the same",
    Check.SIMILAR_POWER to "Power names nearly the same",
    Check.SIMILAR_LABEL_AND_POWER to "Name nearly that of a power net",
    Check.SINGLE_GLOBAL_LABEL to "Name for all sheets used once",
    Check.LOCAL_AND_GLOBAL_LABEL to "One name for a sheet and for all",
    Check.LOCAL_AND_GLOBAL_POWER to "One power name for a sheet and for all",
    Check.UNIT_FOOTPRINTS_DIFFER to "Units with other footprints",
    Check.UNIT_NETS_DIFFER to "Shared pin on two nets",
    Check.NAMES_CONFLICT to "Two names on one net",
    Check.NOT_A_BUS_MEMBER to "Net isn\u2019t in the bus",
    Check.BUSES_CONFLICT to "Buses share no nets",
    Check.BUS_WIRED_TO_NET to "Bus joined to a wire",
    Check.GROUND_PIN_NOT_GROUND to "Ground pin not on ground",
    Check.STACKED_PIN_SYNTAX to "Pin name looks like several",
    Check.FIELD_NAME_SPACE to "Space around a field\u2019s name",
    Check.EMPTY_LABEL to "Empty name",
    Check.EMPTY_POWER_VALUE to "Power symbol without a net",
    Check.DUPLICATE_SHEET_SUFFIX to "Sheets name parts the same",
    Check.REFERENCE_SUFFIX_MISMATCH to "Part name doesn\u2019t fit its sheet",
    Check.PIN_MAP_UNKNOWN_PAD to "Footprint lacks a pad",
    Check.PIN_MAP_PIN_WITHOUT_PAD to "Pin without a pad",
    Check.PIN_MAP_DUPLICATE_PAD to "Two pins on one pad",
    Check.PIN_MAP_UNKNOWN_PIN to "Pad for a pin that is gone",
    Check.UNRESOLVED_VARIABLE to "Text asks for something unknown",
    Check.UNDEFINED_NET_CLASS to "Unknown net group",
    Check.SIMULATION_MODEL to "Simulation model",
    Check.WIRES_LOOSE to "Wire not connected",
    Check.LIBRARY_SYMBOL_MISSING to "Symbol not in the library",
    Check.LIBRARY_SYMBOL_DIFFERS to "Symbol differs from the library",
    Check.FOOTPRINT_MISSING to "Footprint not found",
    Check.FOOTPRINT_FILTERED to "Footprint may not fit",
    Check.NOT_NUMBERED to "Part without a number",
    Check.EXTRA_UNIT to "Too many units",
    Check.MISSING_UNIT to "Unit not placed",
    Check.MISSING_INPUT to "Input not placed",
    Check.MISSING_BIDIRECTIONAL to "Pin not placed",
    Check.MISSING_POWER_INPUT to "Power pin not placed",
    Check.UNIT_VALUES_DIFFER to "Units with other values",
    Check.DUPLICATE_REFERENCE to "Two parts with one name",
    Check.FOUR_WAY_JUNCTION to "Four wires at one point",
    Check.LABEL_ON_MANY_WIRES to "Name on two wires",
    Check.WIRE_END_LOOSE to "Loose end of a wire",
    Check.VARIANT_SYMBOL_MISSING to "Variant\u2019s symbol not found",
    Check.VARIANT_SYMBOL_DIFFERS to "Variant\u2019s symbol has other pins",
)
