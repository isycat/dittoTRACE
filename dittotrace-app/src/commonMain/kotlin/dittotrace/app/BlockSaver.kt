package dittotrace.app

import dittotrace.files.LibraryTable
import dittotrace.model.LibraryId
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import toolkit.files.systemFiles

/** Puts blocks into the libraries of [design]. */
internal class BlockSaver(private val design: DesignDocument) {
    private val files: FileStore get() = design.context?.files ?: systemFiles

    /** What the block [name] is called in [home], or null where no block can be called that. */
    fun idOf(name: String, home: PartHome): LibraryId? {
        val wanted = name.trim()
        return LibraryId(libraryOf(home), wanted).takeIf { wanted.isNotEmpty() && LibraryId.repaired(wanted) == wanted }
    }

    private fun libraryOf(home: PartHome) = if (home.address == null) design.project.ownLibrary else LibraryId.repaired(home.name)

    /** Saves the [block] with these files as [id], in the place of one that is there. Why it could not, or null. */
    suspend fun save(id: LibraryId, block: Map<String, ByteArray>, home: PartHome): String? = try {
        if (home.address == null) saveInDesign(id, block) else saveOnComputer(id, block, FilePath.of(home.address))
    } catch (failed: FileProblem) {
        failed.message ?: "The library could not be written"
    }

    private fun saveInDesign(id: LibraryId, block: Map<String, ByteArray>): String? {
        val library = "${id.library}${PartBlock.LIBRARY}"
        val directory = "$library/${id.name}$BLOCK/"
        val cleared = design.project.files.keys.filter {
            it.startsWith(directory)
        }.fold(design.project) { all, path -> all.withFile(path, null) }
        val whole = block.entries.fold(cleared) { all, (name, bytes) -> all.withFile(directory + name, bytes) }
        design.change("Save ${id.name}", whole.withRow(LibraryTable.Kind.DESIGN_BLOCKS, LibraryTable.Row(id.library, "$IN_DESIGN$library")))
        return null
    }

    private suspend fun saveOnComputer(id: LibraryId, block: Map<String, ByteArray>, place: FilePath): String? {
        if (files.kind(place) == FileKind.FILE) return "${place.name} is a file that holds symbols only, so it can't take a block"
        val library = if (place.name.endsWith(PartBlock.LIBRARY)) place else place.resolve("${id.library}${PartBlock.LIBRARY}")
        val directory = library.resolve("${id.name}$BLOCK")
        if (files.kind(directory) == null) {
            files.makeDirectories(directory)
        } else {
            files.entries(directory).filter { it.kind == FileKind.FILE && it.path.name !in block }.forEach { files.delete(it.path) }
        }
        for ((name, bytes) in block) files.write(directory.resolve(name), bytes)
        design.shelf.look()
        return null
    }

    private companion object {
        const val BLOCK = ".kicad_block"
    }
}
