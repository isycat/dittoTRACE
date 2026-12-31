package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.model.Uuid
import dittotrace.model.UuidPath
import dittotrace.model.compareNatural
import dittotrace.nets.NetClassFinder
import dittotrace.painting.SheetPainting
import dittotrace.painting.SheetShowing
import dittotrace.project.Project
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.NetFacts
import dittotrace.schematic.PlacedSymbol
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.SheetFile
import dittotrace.schematic.SheetPlace
import dittotrace.schematic.Symbol
import dittotrace.schematic.TopSheet
import dittotrace.schematic.checks.CheckSettings
import dittotrace.schematic.checks.SchematicChecks
import dittotrace.schematic.checks.Violation
import dittotrace.schematic.connectivity.Connectivity
import dittotrace.schematic.connectivity.Nets
import dittotrace.schematic.view.SheetView

/** The schematic of a design with its nets, read from its project. */
internal class OpenSchematic private constructor(val schematic: Schematic, private val nets: Nets) {
    private val facts = nets.facts(NetClassFinder(nets.withLabelClasses(schematic.settings.netClasses)))

    /** Every net by its name, in the order that a person would sort them. */
    val netNames: List<String> = nets.names.filter { it.isNotEmpty() && nets[it]?.isBus == false }.sortedWith(::compareNatural)

    /** The parts on each sheet, by its path, in the order that a person would sort them. Symbols for power are none. */
    val parts: Map<UuidPath, List<SheetPart>> = partsOf(schematic)

    /** The groups on each sheet that have parts in them, by its path. */
    val groups: Map<UuidPath, List<SheetGroup>> =
        schematic.hierarchy.places.associate { it.path to schematic.fileAt(it)?.groupsOf(it.path, parts[it.path].orEmpty()).orEmpty() }

    /** The group [key] with all that is in it, by their handles. */
    fun wholeGroup(key: GroupKey): Set<Int> = schematic.hierarchy[key.sheet]?.let(schematic::fileAt)?.wholeGroup(key.item).orEmpty()

    /** What [key] names, or null where that is gone. */
    fun part(key: PartKey): ChosenPart? = schematic.part(key, nets)

    /** The symbol of the part [key] as it is drawn in the design, or null where that is gone. */
    fun symbol(key: PartKey): LibrarySymbol? {
        val file = schematic.hierarchy[key.sheet]?.let(schematic::fileAt)
        val part = file?.items?.find(key.item) as? Symbol ?: return null
        return file.librarySymbol(part)?.asOn(part)
    }

    /** The sheet at [path], or null where the schematic has none there. */
    fun sheet(path: UuidPath): OpenSheet? =
        SheetView(path, ComputerClock, nets = facts).takeIf { it.update(schematic) }?.let { OpenSheet(it, SheetPainting(it), facts) }

    /** What [checks] find wrong with it. */
    fun check(checks: SchematicChecks, settings: CheckSettings): List<Violation> = checks.check(schematic, nets, settings)

    /** The nets that are on what [handle] names on the sheet at [path], by their names. */
    fun netsOf(path: UuidPath, handle: Int): Set<String> {
        val item = schematic.hierarchy[path]?.let(schematic::fileAt)?.items?.find(handle) ?: return emptySet()
        val ids = if (item is Symbol) nets.sheet(path)?.wiring?.run { pinsOf(item.id).map { items[it].id } }.orEmpty() else listOf(item.id)
        return ids.mapNotNullTo(LinkedHashSet()) { nets.netOf(path, it)?.name?.takeIf(String::isNotEmpty) }
    }

    /** Wires, names and all else but symbols that are on the nets [names], on the sheet at [path]. */
    fun drawnOf(path: UuidPath, names: Set<String>): Set<Int> {
        val file = schematic.hierarchy[path]?.let(schematic::fileAt)
        if (file == null || names.isEmpty()) return emptySet()
        val found = LinkedHashSet<Int>()
        file.items.forEach { handle, item -> if (item !is Symbol && netsOf(path, handle).any { it in names }) found += handle }
        return found
    }

    companion object {
        /** Null for a design without a schematic. It is the one of [before] where nothing on the sheets has changed since. */
        fun of(project: Project, before: OpenSchematic? = null): OpenSchematic? {
            val schematic = project.loadSchematic() ?: return null
            return before?.takeIf { it.schematic === schematic } ?: of(schematic)
        }

        fun of(schematic: Schematic): OpenSchematic = OpenSchematic(schematic, Connectivity(ComputerClock).update(schematic))
    }
}

/** What a new design starts with: one sheet with nothing on it. */
internal fun emptySchematic(): Schematic {
    val sheet = SheetFile(Uuid.random())
    return Schematic(mapOf(FIRST_SHEET to sheet), listOf(TopSheet(sheet.id, FIRST_SHEET, "Sheet 1", "1")))
}

private const val FIRST_SHEET = "schematic/main.dittotrace"

/** One sheet, ready to be looked at. */
internal class OpenSheet(val view: SheetView, val painting: SheetPainting, private val nets: NetFacts) {
    /** The name of the part that is [handle], or null where that is none. */
    fun nameOf(handle: Int?): String? {
        val part = handle?.let { view.file.items[it] } as? Symbol ?: return null
        val name = part.field(FieldKind.REFERENCE)?.text.orEmpty()
        return if (name.startsWith('#')) part.words else name
    }

    /** This sheet in [schematic], a later state of it, or null where that has no such sheet. The nets are those of before. */
    fun with(schematic: Schematic): OpenSheet? = SheetView(view.path, ComputerClock, nets = nets).takeIf {
        it.update(schematic)
    }?.let { OpenSheet(it, SheetPainting(it, before = painting), nets) }
}

/** Names a part of a design: a symbol by its handle on the [sheet] at that path. */
internal data class PartKey(val sheet: UuidPath, val item: Int)

/** A symbol as the list of sheets names it. */
internal class SheetPart(val key: PartKey, val reference: String, val value: String)

private fun partsOf(schematic: Schematic): Map<UuidPath, List<SheetPart>> {
    val symbols = PlacedSymbols(schematic)
    return schematic.hierarchy.places.associate { it.path to schematic.fileAt(it)?.let { file -> partsAt(symbols, it, file) }.orEmpty() }
}

private fun partsAt(symbols: PlacedSymbols, place: SheetPlace, file: SheetFile): List<SheetPart> {
    val parts = ArrayList<SheetPart>()
    file.items.forEach { handle, item ->
        if (item !is Symbol) return@forEach
        val reference = symbols.reference(PlacedSymbol(place, item))
        val value = item.fields.find { it.kind == FieldKind.VALUE }?.text.orEmpty()
        if (!reference.startsWith('#')) parts += SheetPart(PartKey(place.path, handle), reference, value)
    }
    return parts.sortedWith { a, b -> compareNatural(a.reference, b.reference) }
}

/** Which sheet is looked at, and where each was last looked at from. */
internal class SheetSights {
    /** The part that was chosen last and still is, on whichever sheet: the board lights it too. */
    var lit: ChosenPart? by mutableStateOf(null)

    /** The sheet in the view, or null for the first one. */
    var path: UuidPath? by mutableStateOf(null)

    /** Which of the texts are shown, on all sheets. */
    var showing: SheetShowing by mutableStateOf(SheetShowing())

    /** The sheet in the view with its nets, as it was read last. */
    var read: OpenSheet? by mutableStateOf(null)

    /** The sheet in the view as it is while something is carried, or after an edit until it is read again. */
    var trial: OpenSheet? by mutableStateOf(null)

    /** The sheet that is in the view, or null before it is read. */
    val shown: OpenSheet? get() = trial ?: read

    /** Tells the nets of the design, as they were read last. */
    var nets: OpenSchematic? = null

    /** The names of the nets that were chosen in a list, on the sheet in the view. */
    val netsChosen: Set<String> get() = shown?.view?.path?.let { this[it].nets }.orEmpty()

    /** The names of the nets that the item [handle] of the sheet in the view is on. */
    fun netsOf(handle: Int): Set<String> = shown?.view?.path?.let { nets?.netsOf(it, handle) }.orEmpty()

    /** Shows [schematic], the design as it is now, until it is read again. Whether it was, by what is given as [read]. */
    fun follow(schematic: Schematic?) {
        val last = shown?.view?.schematic
        trial = if (schematic == null || last === schematic || read?.view?.schematic === schematic) {
            trial?.takeIf { last === schematic && read?.view?.schematic !== schematic }
        } else {
            shown?.with(schematic)
        }
    }

    /** The parts on the sheet in the view. */
    val partsShown: List<SheetPart> get() = shown?.view?.run { partsAt(PlacedSymbols(schematic), place, file) }.orEmpty()
    private val sights = HashMap<UuidPath, SheetSight>()

    operator fun get(path: UuidPath): SheetSight = sights.getOrPut(path) { SheetSight() }
}

/** How one sheet is looked at. */
internal class SheetSight : FlatSight() {
    /** The items that are chosen, by their handles. */
    var chosen: Set<Int> by mutableStateOf(emptySet())
        private set

    /** The names of the nets that were chosen in a list, until something is chosen on the sheet itself. */
    var nets: Set<String> by mutableStateOf(emptySet())
        private set

    /** Chooses the [nets] by their names, with the [items] that are drawn of them. */
    fun chooseNets(nets: Set<String>, items: Set<Int>) {
        choose(items, emptyList())
        this.nets = nets
    }

    /** The part that is chosen, or null where that is none or something else. */
    var part: PartKey? by mutableStateOf(null)
        private set

    /** What [part] is called. */
    var chosenPart: String? by mutableStateOf(null)
        private set

    /** Chooses the [items] of a sheet with those [parts]. */
    fun choose(items: Set<Int>, parts: List<SheetPart>) {
        val found = items.singleOrNull()?.let { item -> parts.find { it.key.item == item } }
        chosen = items
        nets = emptySet()
        part = found?.key
        chosenPart = found?.reference
    }
}
