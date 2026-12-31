package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.board.files.readFootprint
import dittotrace.model.LibraryId
import dittotrace.project.Project
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.files.readSymbolLibrary
import dittotrace.schematic.whole
import dittotrace.syntax.SyntaxError

/**
 * The parts in the files of libraries. A file is read once for as long as it stays the same, as the libraries of a design can be far
 * larger than the design, which is another one after each edit. One thread at a time can use it.
 */
internal class PartFiles {
    /** What the file at [path] with that [content] has for the [library]. */
    private class Read(
        val path: String,
        val content: ByteArray,
        val library: String,
        val symbols: Map<LibraryId, LibrarySymbol> = emptyMap(),
        val footprint: Footprint? = null,
    ) {
        fun isOf(content: ByteArray, library: String) = content === this.content && library == this.library
    }

    private var known: List<Read> = emptyList()
    private var parts = PartLibraries(emptyMap(), emptyMap())

    /** The libraries whose files are in [project]: the same as the last time while nothing is changed in them. */
    fun of(project: Project): PartLibraries {
        val names = project.head.libraries.flatMap { it.rows }.associate { it.uri.substringAfter("}/") to it.name }
        return of(project.files, { !it.startsWith(PARTS) }) { names[it] ?: it.nameInPath }
    }

    /**
     * What is in those of [files] whose paths are [wanted], in the libraries that [nameOf] says for a file of symbols or a directory of
     * footprints or blocks.
     */
    fun of(files: Map<String, ByteArray>, wanted: (path: String) -> Boolean = { true }, nameOf: (path: String) -> String): PartLibraries {
        val before = known.associateBy { it.path }
        val now = files.keys.filter { PartLibraries.isOfParts(it) && wanted(it) }.map { path ->
            val content = files.getValue(path)
            val library = nameOf(libraryOf(path))
            before[path]?.takeIf { it.isOf(content, library) } ?: read(path, content, library)
        }
        val isSame = now.size == known.size && now.indices.all { now[it] === known[it] }
        if (isSame) return parts
        known = now
        return together(now, nameOf).also { parts = it }
    }

    /** What the library with the file at [path] is called by. */
    private fun libraryOf(path: String): String = when {
        path.endsWith(SYMBOLS) -> path
        path.endsWith(FOOTPRINT) -> path.substringBeforeLast('/', "")
        else -> PartBlock.libraryOf(path)
    }

    private fun read(path: String, content: ByteArray, library: String): Read = when {
        path.endsWith(SYMBOLS) -> Read(path, content, library, symbols = symbolsOf(library, content))
        path.endsWith(FOOTPRINT) -> {
            val id = LibraryId(library, path.substringAfterLast('/').removeSuffix(FOOTPRINT))
            Read(path, content, library, footprint = readable { readFootprint(content).value }?.copy(source = id))
        }
        else -> Read(path, content, library)
    }

    private fun together(all: List<Read>, nameOf: (path: String) -> String): PartLibraries {
        val symbols = LinkedHashMap<LibraryId, LibrarySymbol>()
        val footprints = LinkedHashMap<LibraryId, Footprint>()
        for (one in all) {
            symbols += one.symbols
            one.footprint?.let { footprints[it.source] = it }
        }
        val (powers, parts) = symbols.entries.partition { it.value.isPower }
        val blocks = PartBlock.read(all.associate { it.path to it.content }, nameOf)
        return PartLibraries(parts.associate { it.toPair() }, footprints, blocks, powers.associate { it.toPair() })
    }

    private fun symbolsOf(library: String, content: ByteArray): Map<LibraryId, LibrarySymbol> {
        val all = readable { readSymbolLibrary(content).symbols }.orEmpty()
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

    companion object {
        const val SYMBOLS = ".kicad_sym"
        const val FOOTPRINT = ".kicad_mod"
        private const val PARTS = "parts/"
    }
}
