package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.library.search.LibraryEntry
import dittotrace.library.search.LibraryIndex
import dittotrace.model.LibraryId
import dittotrace.model.compareNatural
import dittotrace.project.Project
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibrarySymbol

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

        /** The parts [own] of a [project], with what is on its sheets and on [board]. */
        fun of(own: PartLibraries, project: Project, board: Board?): PartLibraries {
            val symbols = LinkedHashMap(own.symbols)
            val footprints = LinkedHashMap(own.footprints)
            for (file in project.loadSchematic()?.files?.values.orEmpty()) {
                for (symbol in file.symbols.values) if (!symbol.isPower) symbols.getOrPut(symbol.id) { symbol }
            }
            for (footprint in board?.all<Footprint>().orEmpty()) footprints.getOrPut(footprint.source) { footprint }
            return PartLibraries(symbols, footprints, own.blocks)
        }

        /** The libraries whose files are in [project]. */
        fun ofFiles(project: Project): PartLibraries = PartFiles().of(project)

        /** What is in [files], by their paths, in the libraries that [nameOf] says for a file of symbols or a directory of footprints. */
        fun read(files: Map<String, ByteArray>, nameOf: (path: String) -> String): PartLibraries = PartFiles().of(files, nameOf = nameOf)

        /** Whether a file at [path] holds parts. */
        fun isOfParts(path: String): Boolean =
            path.endsWith(PartFiles.SYMBOLS) || path.endsWith(PartFiles.FOOTPRINT) || PartBlock.isOfBlock(path)

        /** All of [libraries] as one. */
        fun all(libraries: List<PartLibraries>): PartLibraries = PartLibraries(
            libraries.asReversed().fold(emptyMap()) { all, each -> all + each.symbols },
            libraries.asReversed().fold(emptyMap()) { all, each -> all + each.footprints },
            libraries.asReversed().fold(emptyMap()) { all, each -> all + each.blocks },
            libraries.asReversed().fold(emptyMap()) { all, each -> all + each.powers },
        )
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
