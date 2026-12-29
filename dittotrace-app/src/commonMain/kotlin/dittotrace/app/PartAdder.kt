package dittotrace.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.library.search.LibraryEntry
import dittotrace.model.LibraryId
import dittotrace.schematic.PlacedSymbol
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.SymbolOrientation
import dittotrace.schematic.editing.BaseReference
import dittotrace.schematic.editing.baseReference
import dittotrace.schematic.editing.withReference

/** Adds a part to the sheet that [document] shows. It is chosen in a panel, and then hangs on the pointer until it is placed. */
internal class PartAdder(private val document: DesignDocument) {
    /** What there is to choose from, or null until it is read. */
    var libraries: PartLibraries? by mutableStateOf(null)
    var search: String by mutableStateOf("")

    /** The symbol that is chosen, or null. */
    var symbol: LibraryId? by mutableStateOf(null)
        private set
    var footprint: LibraryId? by mutableStateOf(null)

    /** What the part is to be called where that is not the next free name. */
    var name: String? by mutableStateOf(null)

    /** Whether the next part hangs on the pointer once one was placed. */
    var addsAnother: Boolean by mutableStateOf(true)

    /** Whether the part hangs on the pointer. */
    var hangs: Boolean by mutableStateOf(false)
        private set

    /** Where the part that hangs is drawn, for its outline. */
    var outline: Box? by mutableStateOf(null)
        private set

    private var turned = SymbolOrientation.TURN_0
    private var at: Point? = null

    /** The sheet without the part that hangs over it, and with it. */
    private var under: OpenSheet? = null
    private var over: OpenSheet? = null

    /** The name that the part gets. */
    val shownName: String get() = name ?: nextName.orEmpty()
    private var nextName: String? by mutableStateOf(null)

    /** What the search finds, the best first. */
    val found: List<LibraryEntry> by derivedStateOf { libraries?.search(search).orEmpty() }

    /** Goes [by] results on from the chosen one, or to the first. */
    fun step(by: Int) {
        val at = found.indexOfFirst { it.id == symbol }
        found.getOrNull(if (at < 0) 0 else (at + by).coerceIn(found.indices))?.let { choose(it.id) }
    }

    /** Hangs the chosen result on the pointer, or else the first. */
    fun startFound() {
        if (found.none { it.id == symbol }) found.firstOrNull()?.let { choose(it.id) }
        if (found.isNotEmpty()) start()
    }

    fun choose(id: LibraryId) {
        symbol = id
        footprint = libraries?.footprintsFor(id)?.firstOrNull()
        name = null
        nextName = made(Point.ZERO)?.let { (schematic, part) -> nameOf(schematic, part) }
        at?.takeIf { hangs }?.let(::hangAt)
    }

    /** Hangs the part on the pointer. */
    fun start() {
        if (symbol != null) hangs = true
    }

    /** Shows the part with its middle at [place]. */
    fun hangAt(place: Point) {
        at = place
        val sheet = settled()?.takeIf { hangs } ?: return
        val (schematic, part) = made(place) ?: return
        val shown = sheet.with(schematic) ?: return
        over = shown
        document.sheets.trial = shown
        outline = shown.view.file.handleOf(part.id)?.let(shown.view::box)
    }

    fun turn() {
        turned += SymbolOrientation.TURN_90
        at?.let(::hangAt)
    }

    /** Places the part at [place], and gives the design with it. */
    fun placeAt(place: Point): Schematic? {
        val made = made(place)?.first
        putBack()
        name = null
        hangs = addsAnother && made != null
        return made
    }

    /** Takes the part off the pointer. Whether one was there. */
    fun drop(): Boolean = hangs.also {
        putBack()
        hangs = false
    }

    /** Tells the next name once a part was placed. */
    fun goOn() {
        nextName = made(Point.ZERO)?.let { (schematic, part) -> nameOf(schematic, part) }
    }

    /** The sheet without the part that hangs over it. */
    fun settled(): OpenSheet? {
        val shown = document.sheets.shown
        if (shown !== over || under == null) under = shown
        return under
    }

    private fun putBack() {
        val last = settled()
        if (over != null && document.sheets.trial === over) document.sheets.trial = last?.takeIf { it !== document.sheets.read }
        over = null
        under = null
        outline = null
    }

    private fun made(place: Point): Pair<Schematic, Symbol>? {
        val library = symbol?.let { libraries?.symbols?.get(it) } ?: return null
        val schematic = document.project.loadSchematic() ?: return null
        val path = settled()?.view?.place?.file ?: return null
        val made = NewOnSheet(schematic, path).symbol(library, place, turned, footprint?.toString()).schematic ?: return null
        val file = made.files.getValue(path)
        val handles = HashSet<Int>()
        file.items.changesSince(schematic.files.getValue(path).items) { handle, before, _ -> if (before == null) handles += handle }
        val part = handles.firstNotNullOfOrNull { file.items.find(it) as? Symbol } ?: return null
        return (name?.let { named(made, part, it) } ?: made) to part
    }

    private fun placed(schematic: Schematic, part: Symbol): PlacedSymbol? =
        settled()?.view?.path?.let { schematic.hierarchy[it] }?.let { PlacedSymbol(it, part) }

    private fun named(schematic: Schematic, part: Symbol, name: String): Schematic? {
        val placed = placed(schematic, part) ?: return null
        val base = PlacedSymbols(schematic).baseReference(placed, name) as? BaseReference.Found ?: return null
        return schematic.withReference(placed, base.base).schematic
    }

    private fun nameOf(schematic: Schematic, part: Symbol): String? =
        placed(schematic, part)?.let { PlacedSymbols(schematic).reference(it, withUnit = false) }
}
