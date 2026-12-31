package dittotrace.app

import dittotrace.app.NewerPart.Companion.inPlaceOf
import dittotrace.board.Footprint
import dittotrace.board.project.BoardDefaults
import dittotrace.files.LibraryTable
import dittotrace.footprint.libraries.FootprintLibrary
import dittotrace.footprint.libraries.FootprintNameError
import dittotrace.model.LibraryId
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.project.Project
import dittotrace.project.boardSettings
import dittotrace.project.withBoards
import dittotrace.project.withLibraries
import dittotrace.project.withSchematic
import dittotrace.schematic.FieldKind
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
    /** It is in its library, by these names. Null for what of it was not saved. */
    class Done(val symbol: LibraryId?, val footprint: LibraryId?) : SavedPart

    class Refused(val why: String) : SavedPart
}

/** What of a part is to be saved in the library [home]. A [symbol] was [keptAs] before, which the parts drawn from it follow. */
internal class PartToSave(val symbol: LibrarySymbol?, val footprint: Footprint?, val home: PartHome, val keptAs: LibraryId?)

/** Puts parts into the libraries of [design], and into the design where that uses them. */
internal class PartSaver(private val design: DesignDocument) {
    private val files: FileStore get() = design.context?.files ?: systemFiles

    suspend fun save(part: PartToSave): SavedPart {
        listOfNotNull(part.symbol?.name, part.footprint?.source?.name).firstNotNullOfOrNull(::problemWith)?.let {
            return SavedPart.Refused(it)
        }
        return try {
            if (part.home.address == null) saveInDesign(part) else saveOnComputer(part, FilePath.of(part.home.address))
        } catch (failed: FileProblem) {
            SavedPart.Refused(failed.message ?: "The library could not be written")
        } catch (_: SyntaxError) {
            SavedPart.Refused("The file of the library ${part.home.name} can't be read")
        } catch (wrong: FootprintNameError) {
            SavedPart.Refused("A footprint can't be called ${wrong.name} here")
        }
    }

    private fun problemWith(name: String): String? = when {
        name.isBlank() -> "The part has no name yet"
        LibraryId.firstForbidden(name.trim()) >= 0 -> "$name has a sign that no name of a part can have"
        else -> null
    }

    private fun saveInDesign(part: PartToSave): SavedPart {
        // A part of the app that was opened from its library is copied, and what is mounted on it stays as it is.
        val isCopy = part.symbol != null && part.keptAs == null
        val mounted = part.footprint?.let { FootprintsInDesign(design.project).with(it, isCopy) }
        val project = mounted?.first ?: design.project
        val footprint = mounted?.second
        val symbol = part.symbol?.on(footprint)
        val (whole, id) = if (symbol == null) {
            project to null
        } else {
            when (val put = project.withSymbol(symbol, part.keptAs)) {
                is Outcome.Refused -> return SavedPart.Refused(put.reason)
                is Outcome.Done -> put.design
            }
        }
        design.change("Save ${id?.name ?: footprint?.name}", whole)
        return SavedPart.Done(id, footprint)
    }

    private fun LibrarySymbol.on(footprint: LibraryId?) = if (footprint == null) this else with(FieldKind.FOOTPRINT, "$footprint")

    /** This with [symbol] in a library of its own, and what that is called there. */
    private fun Project.withSymbol(symbol: LibrarySymbol, keptAs: LibraryId?): Outcome<Pair<Project, LibraryId>> {
        val table = head.libraries.find { it.kind == LibraryTable.Kind.SYMBOLS } ?: LibraryTable(LibraryTable.Kind.SYMBOLS)
        val row = keptAs?.let { table.row(it.library) }?.takeIf { it.uri.startsWith(IN_DESIGN) }
        val library = row?.name ?: ownLibrary
        val kept =
            row ?: table.row(library)?.takeIf { it.uri.startsWith(IN_DESIGN) } ?: LibraryTable.Row(library, "$IN_DESIGN$library$SYMBOLS")
        val path = kept.uri.removePrefix(IN_DESIGN)
        val new = symbol.copy(id = LibraryId(library, symbol.name.trim()))
        val bytes = when (val put = put(files[path], new, keptAs?.takeIf { it.library == library })) {
            is Outcome.Refused -> return Outcome.Refused(put.reason)
            is Outcome.Done -> put.design
        }
        val changed = withFile(path, bytes).withRow(LibraryTable.Kind.SYMBOLS, kept)
        val drawn = if (keptAs == null) changed else changed.drawnFrom(new, keptAs)
        return if (drawn == null) Outcome.Refused("The schematic uses more units than ${new.name} has") else Outcome.Done(drawn to new.id)
    }

    private suspend fun saveOnComputer(part: PartToSave, place: FilePath): SavedPart {
        if (part.footprint != null && files.kind(place) == FileKind.FILE) {
            return SavedPart.Refused("${part.home.name} is a file that holds symbols only, so it can't take the footprint")
        }
        // The symbol is made ready first, so that nothing is written where it can't be.
        val target = part.footprint?.let { footprintFile(place, part.home, it) }
        val symbol = part.symbol?.on(target?.second)?.let { symbolFile(place, part, it) }
        if (symbol is Outcome.Refused) return SavedPart.Refused(symbol.reason)
        val ready = (symbol as? Outcome.Done)?.design
        if (target != null) {
            val (file, id) = target
            val old = if (files.kind(file) == null) emptyMap() else mapOf(id.name to files.read(file))
            val bytes = FootprintLibrary(id.library, old).with(part.footprint.copy(source = id)).files.getValue(id.name)
            file.parent?.let { files.makeDirectories(it) }
            files.write(file, bytes)
        }
        ready?.let { files.write(it.file, it.bytes) }
        design.shelf.look()
        return SavedPart.Done(ready?.id, target?.second)
    }

    private class Ready(val file: FilePath, val bytes: ByteArray, val id: LibraryId)

    /** The file for [footprint] in the library at [place], and what it is called by that. */
    private suspend fun footprintFile(place: FilePath, home: PartHome, footprint: Footprint): Pair<FilePath, LibraryId> {
        val name = footprint.source.name.trim()
        if (place.name.endsWith(FOOTPRINTS)) return place.resolve("$name$FOOTPRINT_FILE") to LibraryId(home.name, name)
        val directories = files.entries(place).filter { it.kind == FileKind.DIRECTORY && it.path.name.endsWith(FOOTPRINTS) }.map { it.path }
        val wanted = listOf("${footprint.source.library}$FOOTPRINTS", "${LibraryId.repaired(home.name)}$FOOTPRINTS")
        val directory = wanted.firstNotNullOfOrNull { each -> directories.find { it.name == each } } ?: place.resolve(wanted.last())
        return directory.resolve("$name$FOOTPRINT_FILE") to LibraryId(directory.name.nameInPath, name)
    }

    private suspend fun symbolFile(place: FilePath, part: PartToSave, symbol: LibrarySymbol): Outcome<Ready> {
        val known = part.keptAs?.let { fileOf(place, it.library) }
        val file = known ?: fileOf(place, part.home.name) ?: place.resolve("${LibraryId.repaired(part.home.name)}$SYMBOLS")
        val new = symbol.copy(id = LibraryId(file.name.nameInPath, symbol.name.trim()))
        val old = if (files.kind(file) == null) null else files.read(file)
        return when (val put = put(old, new, part.keptAs?.takeIf { known != null })) {
            is Outcome.Refused -> Outcome.Refused(put.reason)
            is Outcome.Done -> Outcome.Done(Ready(file, put.design, new.id))
        }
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
        const val SYMBOLS = ".kicad_sym"
    }
}

/** The footprints in the libraries that are in [project]. */
internal class FootprintsInDesign(private val project: Project) {
    /**
     * The design with [footprint] in a library of its own, and what it is called there. It keeps the library that it is known by where no
     * other place has that, so that what the design is mounted on follows. Parts that are mounted on one that comes with the app get
     * this one instead, unless it [isCopy] beside that.
     */
    fun with(footprint: Footprint, isCopy: Boolean = false): Pair<Project, LibraryId> {
        val name = footprint.source.name.trim()
        val table = project.head.libraries.find { it.kind == LibraryTable.Kind.FOOTPRINTS } ?: LibraryTable(LibraryTable.Kind.FOOTPRINTS)
        fun rowOf(library: String): LibraryTable.Row? {
            val own = LibraryTable.Row(library, "$IN_DESIGN${LibraryId.repaired(library)}$FOOTPRINTS")
            return (table.row(library) ?: own).takeIf { it.uri.startsWith(IN_DESIGN) }
        }
        val known = footprint.source.library.takeIf { it.isNotEmpty() && it != DittoParts.NAME }
        val row = known?.let(::rowOf) ?: rowOf(project.ownLibrary) ?: LibraryTable.Row(OWN, "$IN_DESIGN$OWN$FOOTPRINTS")
        val id = LibraryId(row.name, name)
        val path = "${row.uri.removePrefix(IN_DESIGN).trimEnd('/')}/$name$FOOTPRINT_FILE"
        val old = project.files[path]?.let { mapOf(name to it) }.orEmpty()
        val new = footprint.copy(source = id)
        val bytes = FootprintLibrary(row.name, old).with(new).files.getValue(name)
        return project.withFile(path, bytes).withRow(LibraryTable.Kind.FOOTPRINTS, row).let { made ->
            val old = footprint.source
            if (old.library == DittoParts.NAME &&
                !isCopy
            ) {
                made.onSheets(old, id).mountedOn(new, old)
            } else {
                made.mountedOn(new, if (isCopy) id else old)
            }
        } to id
    }

    /** This with [new] as the footprint of all parts on its sheets that have [old]. */
    private fun Project.onSheets(old: LibraryId, new: LibraryId): Project {
        val schematic = loadSchematic() ?: return this
        fun Symbol.isOnOld() = fields.any { it.kind == FieldKind.FOOTPRINT && it.text == "$old" }
        val files = schematic.files.mapValues { (_, file) ->
            val items = file.items.edited {
                file.items.forEach { handle, item ->
                    if (item is Symbol && item.isOnOld()) {
                        set(handle, item.copy(fields = item.fields.map { if (it.kind == FieldKind.FOOTPRINT) it.withText("$new") else it }))
                    }
                }
            }
            if (items === file.items) file else file.copy(items = items)
        }
        return withSchematic(schematic.withFiles(files))
    }

    /** This with [footprint] for all parts on its boards that have one of that name, or the one that was [known] without a library. */
    private fun Project.mountedOn(footprint: Footprint, known: LibraryId): Project {
        val names = setOfNotNull(footprint.source, known.takeIf { it.library.isEmpty() || it.library == DittoParts.NAME })
        val changed = head.boards.filter { !it.isLocked }.mapNotNull { board ->
            val content = readBoard(board)
            val defaults = BoardDefaults.of(boardSettings(board))
            val new = HashMap<Int, Footprint>()
            content.items.forEach { handle, item ->
                if (item is Footprint && item.source in names) new[handle] = footprint.inPlaceOf(item, content, defaults)
            }
            if (new.isEmpty()) null else board to NewerPart.exchanged(content, new)
        }.toMap()
        return if (changed.isEmpty()) this else withBoards(changed, filled = false)
    }

    private companion object {
        const val OWN = "Own footprints"
    }
}

/** What the library is called that the own parts of this design are in. */
internal val Project.ownLibrary: String get() = LibraryId.repaired(head.name).replace(':', '_')

/** This with [row] in its table of [kind], in the place of the one with that name. */
internal fun Project.withRow(kind: LibraryTable.Kind, row: LibraryTable.Row): Project {
    val table = head.libraries.find { it.kind == kind } ?: LibraryTable(kind)
    if (row in table.rows) return this
    return withLibraries(head.libraries.filter { it.kind != kind } + table.copy(rows = table.rows.filter { it.name != row.name } + row))
}

/** Where the libraries of a design lie that are in it. */
internal const val IN_DESIGN = "\${KIPRJMOD}/"
private const val FOOTPRINT_FILE = ".kicad_mod"
private const val FOOTPRINTS = ".pretty"
