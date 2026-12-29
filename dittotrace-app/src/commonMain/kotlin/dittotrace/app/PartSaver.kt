package dittotrace.app

import dittotrace.files.LibraryTable
import dittotrace.model.LibraryId
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.project.Project
import dittotrace.project.withLibraries
import dittotrace.project.withSchematic
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.Symbol
import dittotrace.schematic.editing.PutSymbol
import dittotrace.schematic.editing.SymbolSet
import dittotrace.schematic.editing.UpdateSymbols
import dittotrace.schematic.files.readSymbolLibrary
import dittotrace.schematic.files.writeSymbolLibrary
import dittotrace.syntax.SyntaxError
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import toolkit.files.systemFiles

/** The library that a part is saved in: the design's own, or one on the computer at [address]. */
internal data class PartHome(val name: String, val address: String? = null)

internal val PartLibrary.home: PartHome get() = PartHome(name, address)

/** The design as the library that its own parts are in. */
internal val DesignDocument.home: PartHome get() = PartHome(project.head.name)

/** What came of saving a part. */
internal sealed interface SavedPart {
    /** It is in its library, as [id]. */
    class Done(val id: LibraryId) : SavedPart

    class Refused(val why: String) : SavedPart
}

/** Puts parts into the libraries of [design], and into the design where that uses them. */
internal class PartSaver(private val design: DesignDocument) {
    private val files: FileStore get() = design.context?.files ?: systemFiles

    /** Saves [symbol] in [home]. It was [keptAs] before, which the parts of the design that are drawn from it follow. */
    suspend fun save(symbol: LibrarySymbol, home: PartHome, keptAs: LibraryId?): SavedPart {
        val name = symbol.name.trim()
        if (name.isEmpty()) return SavedPart.Refused("The part has no name yet")
        if (LibraryId.firstForbidden(name) >= 0) return SavedPart.Refused("$name has a sign that no name of a part can have")
        return try {
            if (home.address == null) saveInDesign(symbol, keptAs) else saveOnComputer(symbol, home, FilePath.of(home.address), keptAs)
        } catch (failed: FileProblem) {
            SavedPart.Refused(failed.message ?: "The library could not be written")
        } catch (_: SyntaxError) {
            SavedPart.Refused("The file of the library ${home.name} can't be read")
        }
    }

    private fun saveInDesign(symbol: LibrarySymbol, keptAs: LibraryId?): SavedPart {
        val project = design.project
        val table = project.head.libraries.find { it.kind == LibraryTable.Kind.SYMBOLS } ?: LibraryTable(LibraryTable.Kind.SYMBOLS)
        val row = keptAs?.let { table.row(it.library) }?.takeIf { it.uri.startsWith(HERE) }
        val library = row?.name ?: LibraryId.repaired(project.head.name).replace(':', '_')
        val kept = row ?: table.row(library)?.takeIf { it.uri.startsWith(HERE) } ?: LibraryTable.Row(library, "$HERE$library$SYMBOLS")
        val path = kept.uri.removePrefix(HERE)
        val new = symbol.copy(id = LibraryId(library, symbol.name.trim()))
        val bytes = when (val put = put(project.files[path], new, keptAs?.takeIf { it.library == library })) {
            is Outcome.Refused -> return SavedPart.Refused(put.reason)
            is Outcome.Done -> put.design
        }
        val rows = table.rows.filter { it.name != library } + kept
        val tables = project.head.libraries.filter { it.kind != LibraryTable.Kind.SYMBOLS } + table.copy(rows = rows)
        val changed = project.withFile(path, bytes).withLibraries(tables)
        design.change("Save ${new.name}", if (keptAs == null) changed else changed.drawnFrom(new, keptAs) ?: return tooFewUnits(new))
        return SavedPart.Done(new.id)
    }

    private suspend fun saveOnComputer(symbol: LibrarySymbol, home: PartHome, place: FilePath, keptAs: LibraryId?): SavedPart {
        val known = keptAs?.let { fileOf(place, it.library) }
        val file = known ?: fileOf(place, home.name) ?: place.resolve("${LibraryId.repaired(home.name)}$SYMBOLS")
        val new = symbol.copy(id = LibraryId(file.name.nameInPath, symbol.name.trim()))
        val old = if (files.kind(file) == null) null else files.read(file)
        val bytes = when (val put = put(old, new, keptAs?.takeIf { known != null })) {
            is Outcome.Refused -> return SavedPart.Refused(put.reason)
            is Outcome.Done -> put.design
        }
        files.write(file, bytes)
        design.shelf.look()
        return SavedPart.Done(new.id)
    }

    /** The file with the symbols of [library] at [place] or in it, or null. */
    private suspend fun fileOf(place: FilePath, library: String): FilePath? = when (files.kind(place)) {
        null -> null
        FileKind.FILE -> place
        else -> files.entries(place).map { it.path }.find { it.name == "$library$SYMBOLS" }
    }

    /** The library of symbols in [bytes] with [symbol] in it, in the place of [replacing] where that is in there. */
    private fun put(bytes: ByteArray?, symbol: LibrarySymbol, replacing: LibraryId?): Outcome<ByteArray> {
        val set = SymbolSet(bytes?.let { readSymbolLibrary(it).symbols }.orEmpty())
        return when (val put = PutSymbol(symbol, replacing?.name?.takeIf { it in set.symbols }).applyTo(set)) {
            is Outcome.Refused -> Outcome.Refused(put.reason)
            is Outcome.Done -> Outcome.Done(writeSymbolLibrary(put.design.symbols.values))
        }
    }

    private fun tooFewUnits(symbol: LibrarySymbol) = SavedPart.Refused("The schematic uses more units than ${symbol.name} has")

    /** This with all parts that were drawn from [old] drawn from [symbol], or null where they can't be. */
    private fun Project.drawnFrom(symbol: LibrarySymbol, old: LibraryId): Project? {
        val schematic = loadSchematic() ?: return this
        val uses = schematic.files.mapValues { (_, file) ->
            val handles = HashMap<Int, LibrarySymbol>()
            file.items.forEach { handle, item -> if (item is Symbol && item.source == old) handles[handle] = symbol }
            handles
        }.filterValues { it.isNotEmpty() }
        if (uses.isEmpty()) return this
        return (UpdateSymbols(uses, Uuid.random(), KEEPS_OWN).applyTo(schematic) as? Outcome.Done)?.let { withSchematic(it.design) }
    }

    private companion object {
        const val HERE = "\${KIPRJMOD}/"
        const val SYMBOLS = ".kicad_sym"
    }
}
