package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.files.readFootprint
import dittotrace.library.search.LibraryEntry
import dittotrace.library.search.LibraryIndex
import dittotrace.model.LibraryId
import dittotrace.model.compareNatural
import dittotrace.project.Project
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.files.readSymbolLibrary
import dittotrace.schematic.whole
import dittotrace.syntax.SyntaxError

/** The symbols and footprints that a design has in its own libraries, on its sheets and on its boards. */
internal class PartLibraries(
    val symbols: Map<LibraryId, LibrarySymbol>,
    val footprints: Map<LibraryId, Footprint>,
    /** The finished blocks. */
    val blocks: Map<LibraryId, PartBlock> = emptyMap(),
    /** The symbols that stand for power, which are no parts. */
    val powers: Map<LibraryId, LibrarySymbol> = emptyMap(),
) {
    private val entries by lazy {
        symbols.entries.flatMap { (id, symbol) -> LibraryEntry.ofSymbols(id.library, mapOf(id.name to symbol)) } +
            footprints.entries.map { (id, footprint) -> LibraryEntry.of(id.library, footprint) }
    }
    private val index by lazy { LibraryIndex(entries) }
    private val symbolEntries by lazy { entries.filter { it.kind == LibraryEntry.Kind.SYMBOL }.associateBy { it.id } }

    val isEmpty: Boolean get() = symbols.isEmpty() && footprints.isEmpty() && blocks.isEmpty()

    /** The symbols that all words of [text] are found in, the best first, or all by their names. */
    fun search(text: String, most: Int = MOST): List<LibraryEntry> = if (text.isBlank()) {
        symbolEntries.values.sortedWith { a, b -> compareNatural(a.id.name, b.id.name) }.take(most)
    } else {
        index.search(text, setOf(LibraryEntry.Kind.SYMBOL), most).map { it.entry }
    }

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
            val own = ofFiles(project)
            val symbols = LinkedHashMap(own.symbols)
            val footprints = LinkedHashMap(own.footprints)
            for (file in project.loadSchematic()?.files?.values.orEmpty()) {
                for (symbol in file.symbols.values) if (!symbol.isPower) symbols.getOrPut(symbol.id) { symbol }
            }
            for (footprint in board?.all<Footprint>().orEmpty()) footprints.getOrPut(footprint.source) { footprint }
            return PartLibraries(symbols, footprints, own.blocks)
        }

        /** The libraries whose files are in [project]. */
        fun ofFiles(project: Project): PartLibraries {
            val names = project.head.libraries.flatMap { it.rows }.associate { it.uri.substringAfter("}/") to it.name }
            return read(project.files.filterKeys { !it.startsWith(PARTS) }) { names[it] ?: it.nameInPath }
        }

        /** What is in [files], by their paths, in the libraries that [nameOf] says for a file of symbols or a directory of footprints. */
        fun read(files: Map<String, ByteArray>, nameOf: (path: String) -> String): PartLibraries {
            val symbols = LinkedHashMap<LibraryId, LibrarySymbol>()
            val footprints = LinkedHashMap<LibraryId, Footprint>()
            for ((path, bytes) in files) {
                if (path.endsWith(SYMBOLS)) {
                    symbols += symbolsOf(nameOf(path), bytes)
                } else if (path.endsWith(FOOTPRINT)) {
                    val id = LibraryId(nameOf(path.substringBeforeLast('/', "")), path.substringAfterLast('/').removeSuffix(FOOTPRINT))
                    readable { readFootprint(bytes).value }?.let { footprints[id] = it.copy(source = id) }
                }
            }
            val (powers, parts) = symbols.entries.partition { it.value.isPower }
            return PartLibraries(
                parts.associate {
                    it.toPair()
                },
                footprints,
                PartBlock.read(files, nameOf),
                powers.associate { it.toPair() },
            )
        }

        /** Whether a file at [path] holds parts. */
        fun isOfParts(path: String): Boolean = path.endsWith(SYMBOLS) || path.endsWith(FOOTPRINT) || PartBlock.isOfBlock(path)

        /** All of [libraries] as one. */
        fun all(libraries: List<PartLibraries>): PartLibraries = PartLibraries(
            libraries.asReversed().fold(emptyMap()) { all, each -> all + each.symbols },
            libraries.asReversed().fold(emptyMap()) { all, each -> all + each.footprints },
            libraries.asReversed().fold(emptyMap()) { all, each -> all + each.blocks },
            libraries.asReversed().fold(emptyMap()) { all, each -> all + each.powers },
        )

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

/** What kind of part this is, in a word: the first of its keywords, and of those that only write it out the longest. */
internal val LibraryEntry.kindWord: String get() {
    val words = keywords.split(' ', ',').filter { it.isNotEmpty() }
    var word = words.firstOrNull() ?: return ""
    for (next in words) if (next.length > word.length && next.startsWith(word, ignoreCase = true)) word = next
    return word
}

/** The footprint that this says it is mounted on, or null. */
internal val LibrarySymbol.usualFootprint: String? get() = field(FieldKind.FOOTPRINT)?.text?.takeIf { it.isNotEmpty() }

/** What a library is called by the path of its file or directory. */
internal val String.nameInPath: String get() = substringAfterLast('/').substringBeforeLast('.')
