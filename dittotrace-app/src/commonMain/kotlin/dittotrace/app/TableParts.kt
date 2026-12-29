package dittotrace.app

import dittotrace.model.LibraryId
import dittotrace.model.Outcome
import dittotrace.model.UuidPath
import dittotrace.model.compareNatural
import dittotrace.project.withSchematic
import dittotrace.schematic.FieldKind
import dittotrace.schematic.PlacedSymbol
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.editing.EditSymbols
import dittotrace.schematic.editing.SymbolAttribute
import dittotrace.schematic.editing.SymbolSpot

/** One part of a design as a table shows it, with all of its units. */
internal class TablePart(val key: PartKey, val reference: String, units: List<PlacedSymbol>, val spots: Set<SymbolSpot>) {
    private val first = units.first()
    private val texts = first.symbol.fields.filterNot { it.kind == FieldKind.REFERENCE }.associate { it.name to it.text }

    /** The paths under which a board can know it. */
    val onBoard: Set<UuidPath> = units.mapTo(HashSet()) { UuidPath(it.place.path.steps.drop(1)) + it.symbol.id }
    val value: String = first.symbol.field(FieldKind.VALUE)?.text.orEmpty()
    val footprint: String = first.symbol.field(FieldKind.FOOTPRINT)?.text.orEmpty()
    val sheet: String = first.place.name
    val isFitted: Boolean = units.none { it.symbol.attributes.isNotFitted }
    val isInPartsList: Boolean = units.none { it.symbol.attributes.isExcludedFromParts }
    val isLocked: Boolean = units.any { it.symbol.isLocked }

    /** The names of what it says beside the usual. */
    val ownFields: Set<String>
        get() = texts.keys.filterTo(LinkedHashSet()) { name ->
            PartFact.entries.none { it.isCalled(name) } && name != FieldKind.VALUE.fixedName && name != FieldKind.FOOTPRINT.fixedName
        }

    /** The field that says its [fact], by the name that it has here. */
    fun nameOf(fact: PartFact): String = texts.keys.find(fact::isCalled) ?: fact.names.first()

    operator fun get(fact: PartFact): String = texts[nameOf(fact)].orEmpty()

    operator fun get(field: String): String = texts[field].orEmpty()

    /** The value and package, as `100 nF, 0402`. */
    val about: String get() = listOf(value, packageOf(footprint)).filter(String::isNotEmpty).joinToString()

    /** The kind of part it is by the letters of its name, and for those with sizes the value too. */
    val group: String
        get() {
            val kind = if ("MountingHole" in footprint) PartFamily.HOLES else PartFamily.of(reference)
            return if (kind.hasSizes && value.isNotEmpty()) "${kind.title}, $value" else kind.title
        }

    companion object {
        /** All parts of [schematic] in the order that a person would sort them. Symbols for power are none. */
        fun of(schematic: Schematic): List<TablePart> {
            val symbols = PlacedSymbols(schematic)
            val units = LinkedHashMap<Any, MutableList<PlacedSymbol>>()
            for (placed in symbols.all) {
                val reference = symbols.reference(placed, withUnit = false)
                if (reference.startsWith('#') || symbols.drawn(placed)?.isPower == true) continue
                val isOneOfMany = (symbols.drawn(placed)?.unitCount ?: 1) > 1 && !reference.endsWith('?')
                // Those without a number, and two by the same name, are parts of their own.
                val own: Any = if (isOneOfMany) reference to placed.symbol.source else placed.place.path to placed.symbol.id
                units.getOrPut(own) { ArrayList() } += placed
            }
            val handles = HandlesByFile(schematic)
            return units.values.mapNotNull { all -> handles.part(symbols.reference(all.first(), withUnit = false), all) }
                .sortedWith { a, b -> compareNatural(a.reference, b.reference) }
        }
    }

    private class HandlesByFile(private val schematic: Schematic) {
        private val known = HashMap<String, Map<Symbol, Int>>()

        private fun spotOf(placed: PlacedSymbol): SymbolSpot? {
            val path = placed.place.file ?: return null
            val handles = known.getOrPut(path) {
                buildMap { schematic.files[path]?.items?.forEach { handle, item -> if (item is Symbol) put(item, handle) } }
            }
            return handles[placed.symbol]?.let { SymbolSpot(path, it) }
        }

        fun part(reference: String, units: List<PlacedSymbol>): TablePart? {
            val sorted = units.sortedBy { it.unit }
            val key = PartKey(sorted.first().place.path, spotOf(sorted.first())?.handle ?: return null)
            return TablePart(key, reference, sorted, sorted.mapNotNullTo(LinkedHashSet(), ::spotOf))
        }
    }
}

/** What fields say that libraries call by many names, the usual one first. */
internal enum class PartFact(val title: String, val names: List<String>) {
    MAKER("Maker", listOf("Manufacturer", "Manufacturer_Name", "Mfr", "Maker")),
    NUMBER(
        "Maker’s number",
        listOf("MPN", "Manufacturer Part Number", "Manufacturer_Part_Number", "PCBWay_MPN", "Mfr. Part #", "Mfr. Part No.", "Part Number"),
    ),
    ;

    fun isCalled(field: String): Boolean = names.any { it.equals(field, ignoreCase = true) }
}

/** The kinds of parts by the letters that their names begin with. */
private enum class PartFamily(val title: String, val letters: Set<String>, val hasSizes: Boolean = false) {
    CAPACITORS("Capacitors", setOf("C"), hasSizes = true),
    RESISTORS("Resistors", setOf("R", "RN"), hasSizes = true),
    COILS("Inductors", setOf("L", "FB"), hasSizes = true),
    CHIPS("Chips", setOf("U", "IC")),
    DIODES("Diodes", setOf("D", "LED")),
    TRANSISTORS("Transistors", setOf("Q")),
    CONNECTORS("Connectors", setOf("J", "P", "CN", "X")),
    SWITCHES("Switches", setOf("SW", "S", "K")),
    CRYSTALS("Crystals", setOf("Y")),
    FUSES("Fuses", setOf("F")),
    HOLES("Mounting holes", setOf("H", "MH")),
    TEST_POINTS("Test points", setOf("TP")),
    OTHERS("Other parts", emptySet()),
    ;

    companion object {
        fun of(reference: String): PartFamily = reference.takeWhile { it.isLetter() }.uppercase().let { letters ->
            entries.find { letters in it.letters } ?: OTHERS
        }
    }
}

/** Changes all [parts] of the design at once, as one step that can be undone. Those that are locked stay. */
internal class PartsEdits(private val design: DesignDocument, parts: List<TablePart>) {
    private val parts = parts.filter { !it.isLocked }

    fun setValue(text: String) = write("Change value", text) { FieldKind.VALUE.fixedName!! }

    fun setFootprint(id: String) = write("Change footprint", id) { FieldKind.FOOTPRINT.fixedName!! }

    fun set(fact: PartFact, text: String) = write("Change ${fact.title.lowercase()}", text) { it.nameOf(fact) }

    fun set(field: String, text: String) = write("Change $field", text) { field }

    fun mark(name: String, left: SymbolAttribute, isLeftOut: Boolean) = change(name) {
        EditSymbols(parts.flatMapTo(HashSet()) { it.spots }, attributes = mapOf(left to isLeftOut)).applyTo(it)
    }

    /** Writes [text] into the field that [nameOf] gives for each part. */
    private fun write(name: String, text: String, nameOf: (TablePart) -> String) = change(name) { schematic ->
        parts.groupBy(nameOf).entries.fold(Outcome.Done(schematic) as Outcome<Schematic>) { now, (field, all) ->
            if (now !is Outcome.Done) return@fold now
            EditSymbols(all.flatMapTo(HashSet()) { it.spots }, mapOf(field to text)).applyTo(now.design)
        }
    }

    private fun change(name: String, make: (Schematic) -> Outcome<Schematic>) {
        val before = design.project.loadSchematic() ?: return
        val after = (make(before) as? Outcome.Done)?.design ?: return
        if (after != before) design.change(name, design.project.withSchematic(after))
    }

    /** The footprints that the libraries of the design have, and those in use. */
    fun footprints(): List<LibraryId> = design.shelf.all.footprints.keys.sortedWith { a, b -> compareNatural(a.name, b.name) }
}
