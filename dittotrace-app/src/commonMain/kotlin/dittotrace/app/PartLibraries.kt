package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.files.readFootprint
import dittotrace.library.search.LibraryEntry
import dittotrace.library.search.LibraryIndex
import dittotrace.model.LibraryId
import dittotrace.project.Project
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.files.readSymbolLibrary
import dittotrace.schematic.whole
import dittotrace.syntax.SyntaxError

/** The symbols and footprints that a design has in its own libraries, on its sheets and on its boards. */
internal class PartLibraries(val symbols: Map<LibraryId, LibrarySymbol>, val footprints: Map<LibraryId, Footprint>) {
    private val entries = symbols.entries.flatMap { (id, symbol) -> LibraryEntry.ofSymbols(id.library, mapOf(id.name to symbol)) } +
        footprints.entries.map { (id, footprint) -> LibraryEntry.of(id.library, footprint) }
    private val index = LibraryIndex(entries)
    private val symbolEntries = entries.filter { it.kind == LibraryEntry.Kind.SYMBOL }.associateBy { it.id }

    /** The symbols that all words of [text] are found in, the best first. */
    fun search(text: String): List<LibraryEntry> = index.search(text, setOf(LibraryEntry.Kind.SYMBOL), MOST).map { it.entry }

    /** The footprints that suit the symbol [id], the usual one first, also where no library has that. */
    fun footprintsFor(id: LibraryId): List<LibraryId> {
        val entry = symbolEntries[id] ?: return emptyList()
        val used = listOfNotNull(entry.footprint)
        return (used + index.footprintsFor(entry).map { it.id }).distinct()
    }

    companion object {
        /** The most that a search shows. */
        private const val MOST = 60
        private const val SYMBOLS = ".kicad_sym"
        private const val FOOTPRINT = ".kicad_mod"
        private const val PARTS = "parts/"

        /** The libraries of [project], with what is on its sheets and on [board]. */
        fun of(project: Project, board: Board?): PartLibraries {
            val names = project.head.libraries.flatMap { it.rows }.associate { it.uri.substringAfter("}/") to it.name }
            val symbols = LinkedHashMap<LibraryId, LibrarySymbol>()
            val footprints = LinkedHashMap<LibraryId, Footprint>()
            for ((path, bytes) in project.files) {
                if (path.startsWith(PARTS)) continue
                if (path.endsWith(SYMBOLS)) {
                    val name = names[path] ?: path.substringAfterLast('/').removeSuffix(SYMBOLS)
                    symbols += symbolsOf(name, bytes)
                } else if (path.endsWith(FOOTPRINT)) {
                    val folder = path.substringBeforeLast('/', "")
                    val library = names[folder] ?: folder.substringAfterLast('/').substringBeforeLast('.')
                    readable { readFootprint(bytes).value }?.let { footprint ->
                        val id = LibraryId(library, path.substringAfterLast('/').removeSuffix(FOOTPRINT))
                        footprints[id] = footprint.copy(source = id)
                    }
                }
            }
            for (file in project.loadSchematic()?.files?.values.orEmpty()) {
                for (symbol in file.symbols.values) {
                    symbols.getOrPut(symbol.id) {
                        symbol
                    }
                }
            }
            for (footprint in board?.all<Footprint>().orEmpty()) footprints.getOrPut(footprint.source) { footprint }
            return PartLibraries(symbols.filterValues { !it.isPower }, footprints)
        }

        private fun symbolsOf(library: String, bytes: ByteArray): Map<LibraryId, LibrarySymbol> {
            val all = readable { readSymbolLibrary(bytes).symbols }.orEmpty()
            return all.entries.mapNotNull { (name, symbol) ->
                val id = LibraryId(library, name)
                symbol.whole(all::get)?.let { id to it.copy(id = id) }
            }.toMap()
        }

        /** What [read] gives, or null where a file breaks the rules of its kind: the others can still be used. */
        private fun <T> readable(read: () -> T): T? = try {
            read()
        } catch (_: SyntaxError) {
            null
        }
    }
}

/** What stands under the name of a part that was found: what it is, and what it is mounted on. */
internal fun LibraryEntry.inWords(): String = listOfNotNull(description.takeIf { it.isNotEmpty() }, footprint?.name).joinToString(", ")

/** The footprint that this says it is mounted on, or null. */
internal val LibrarySymbol.usualFootprint: String? get() = field(FieldKind.FOOTPRINT)?.text?.takeIf { it.isNotEmpty() }
