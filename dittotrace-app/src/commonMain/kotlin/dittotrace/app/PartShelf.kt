package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.files.LibraryTable
import dittotrace.footprint.libraries.forLibrary
import dittotrace.model.LibraryId
import dittotrace.model.Table
import dittotrace.project.Project
import dittotrace.project.withLibraries
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.files.systemFiles

/** A library that a design takes parts from. */
internal class PartLibrary(
    val name: String,
    val kind: Kind,
    val parts: PartLibraries,
    /** Where it lies on the computer, or null for one that is in the design or in the app. */
    val address: String? = null,
    val isFound: Boolean = true,
    /** Its parts as they are in files of libraries, and not as the design uses them. */
    val kept: PartLibraries = parts,
) {
    enum class Kind { DESIGN, APP, COMPUTER }

    val key: String get() = "$kind $name"
}

/** The libraries of the design in [document]: what is in it, what comes with the app, and the directories that it names. */
internal class PartShelf(private val document: DesignDocument) {
    /** The libraries, or null until they are read. */
    var libraries: List<PartLibrary>? by mutableStateOf(null)
        private set

    /** The parts of all libraries. */
    var all: PartLibraries = NO_PARTS
        private set

    /** What can be newer than the design: the libraries on the computer, before those whose files are in it. */
    val newest: PartLibraries
        get() = PartLibraries.all(libraries.orEmpty().sortedByDescending { it.kind }.map { it.kept })

    /** What the schematic is checked against. It is another one only when the libraries are other ones. */
    var known: KnownParts by mutableStateOf(KnownParts(NO_PARTS))
        private set

    /** The footprint [id] as a library has it, or as it is on a board where none does. */
    fun footprint(id: LibraryId): Footprint? {
        val all = libraries.orEmpty()
        val found = all.firstNotNullOfOrNull { it.kept.footprints[id] ?: it.parts.footprints[id] }
        if (found != null) return found.forLibrary().copy(source = id)
        val (known, own) = all.filter { it.kind == PartLibrary.Kind.DESIGN }.firstNotNullOfOrNull { it.footprintCalled(id.name) }
            ?: return null
        return own.forLibrary().copy(source = known)
    }

    /** One of the design with that [name], as symbols can still name the library that it was copied from. */
    private fun PartLibrary.footprintCalled(name: String): Pair<LibraryId, Footprint>? =
        listOf(kept, parts).firstNotNullOfOrNull { known -> known.footprints.entries.find { it.key.name == name }?.toPair() }

    private val files: FileStore get() = document.context?.files ?: systemFiles

    /** What was read from the computer, by where it lies. */
    private val read = HashMap<String, PartLibraries?>()
    private var looks by mutableIntStateOf(0)

    /** Reads the libraries anew when the design changes, and those on the computer when it is asked to [look] again. */
    @Composable
    fun Kept() = LaunchedEffect(document.project, looks) { take(document.project) }

    /** The parts in the files of the design, and the turn of who reads them. */
    private val ownFiles = PartFiles()
    private val turn = Mutex()

    /** The design that was taken last, and how often it was asked to [look] by then. */
    private var taken: Pair<Project, Int>? = null

    /** Reads the libraries of [project]. Several can ask at once, as each panel that needs them does, and it is done once for all of them. */
    suspend fun take(project: Project) = turn.withLock {
        val asked = looks
        if (taken?.first === project && taken?.second == asked) return@withLock
        read(project)
        taken = project to asked
    }

    private suspend fun read(project: Project) {
        val named = placesOf(project).map { (name, address) ->
            val parts = read.getOrPut(address) { readAt(name, address) }
            PartLibrary(name, PartLibrary.Kind.COMPUTER, parts ?: NO_PARTS, address, isFound = parts != null)
        }
        val (found, together) = withContext(Background) {
            val used = Board(Table.of(project.head.boards.flatMap { project.readBoard(it).all<Footprint>() }))
            val kept = ownFiles.of(project)
            val own = PartLibrary(project.head.name, PartLibrary.Kind.DESIGN, PartLibraries.of(kept, project, used), kept = kept)
            val app = PartLibrary(DittoParts.NAME, PartLibrary.Kind.APP, DittoParts.libraries)
            (listOf(own, app) + named).let { it to PartLibraries.all(it.map(PartLibrary::parts)) }
        }
        all = together
        libraries = found
        val now = withContext(Background) { KnownParts(newest).takeIf { !it.isLike(known) } }
        if (now != null) known = now
    }

    /** Reads the libraries on the computer again, as their files may have changed. */
    fun look() {
        read.clear()
        looks++
    }

    /** Adds what is in [directory] as a library of the design. An empty one is a new library. Why it could not, or null. */
    suspend fun add(directory: FilePath): String? {
        val taken = libraries.orEmpty().map { it.name }.toSet()
        val name = freeName(directory.name.ifEmpty { directory.text }, taken)
        val isNew = files.kind(directory) == FileKind.DIRECTORY && files.entries(directory).all { it.path.name.startsWith('.') }
        return name(name, directory, "Add ${directory.name}", isNew)
    }

    /** Takes [library] from [directory], where it lies now. Why it could not, or null. */
    suspend fun find(library: PartLibrary, directory: FilePath): String? = name(library.name, directory, "Find ${library.name}")

    private suspend fun name(name: String, directory: FilePath, edit: String, isNew: Boolean = false): String? {
        val parts = readAt(name, directory.text)
        if (parts == null || (parts.isEmpty && !isNew)) return "There are no parts in ${directory.name}"
        read[directory.text] = parts
        val row = LibraryTable.Row(name, directory.text)
        val kinds = setOfNotNull(
            LibraryTable.Kind.SYMBOLS.takeIf { parts.symbols.isNotEmpty() || isNew },
            LibraryTable.Kind.FOOTPRINTS.takeIf { parts.footprints.isNotEmpty() },
            LibraryTable.Kind.DESIGN_BLOCKS.takeIf { parts.blocks.isNotEmpty() },
        )
        change(edit) { kind, rows ->
            val at = rows.indexOfFirst { it.name == name }
            val others = rows.filter { it.name != name }
            if (kind !in kinds) {
                others
            } else {
                others.take(if (at < 0) others.size else at) + row + others.drop(if (at < 0) others.size else at)
            }
        }
        return null
    }

    /** Lets go of [library]. What the design uses of it stays. */
    fun remove(library: PartLibrary) = change("Remove ${library.name}") { _, rows ->
        rows.filter { it.name != library.name || it.isInProject }
    }

    private fun change(name: String, rows: (LibraryTable.Kind, List<LibraryTable.Row>) -> List<LibraryTable.Row>) {
        val project = document.project
        val changed = LibraryTable.Kind.entries.mapNotNull { kind ->
            val before = project.head.libraries.find { it.kind == kind }
            val after = rows(kind, before?.rows.orEmpty())
            LibraryTable(kind, after).takeIf { after.isNotEmpty() || before != null }
        }
        document.change(name, project.withLibraries(changed))
    }

    /**
     * The parts in the file or directory at [address], or null where there is none. They are called by the files and directories that they
     * are in, as KiCad does it, so that parts of a design that came from there are known again.
     */
    private suspend fun readAt(name: String, address: String): PartLibraries? {
        val place = FilePath.of(address)
        val contents = LinkedHashMap<String, ByteArray>()
        when (files.kind(place)) {
            null -> return null
            FileKind.FILE -> contents[place.name] = files.read(place)
            else -> gather(place, "", DEPTH, contents)
        }
        return withContext(Background) { PartLibraries.read(contents) { it.nameInPath.ifEmpty { name } } }
    }

    private suspend fun gather(directory: FilePath, path: String, depth: Int, into: MutableMap<String, ByteArray>) {
        for (entry in files.entries(directory).sortedBy { it.path.name }) {
            val inside = path + entry.path.name
            if (entry.kind != FileKind.DIRECTORY) {
                if (PartLibraries.isOfParts(inside)) into[inside] = files.read(entry.path)
            } else if (depth > 0 && !entry.path.name.startsWith('.')) {
                gather(entry.path, "$inside/", depth - 1, into)
            }
        }
    }

    companion object {
        private val NO_PARTS = PartLibraries(emptyMap(), emptyMap())

        /** How many directories deep a library is read. */
        private const val DEPTH = 3

        private val LibraryTable.Row.isInProject get() = uri.startsWith("\${KIPRJMOD}/")

        /** The names of the libraries of [project] that lie outside it, and where. */
        private fun placesOf(project: Project): Map<String, String> = project.head.libraries.flatMap { it.rows }
            .filter { !it.isInProject && !it.isDisabled && !it.uri.startsWith('$') }.associate { it.name to it.uri }

        private fun freeName(wanted: String, taken: Set<String>): String =
            (listOf(wanted) + (2..taken.size + 2).map { "$wanted $it" }).first { it !in taken }
    }
}
