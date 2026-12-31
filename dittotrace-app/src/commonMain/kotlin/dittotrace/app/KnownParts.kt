package dittotrace.app

import dittotrace.model.LibraryId
import dittotrace.model.Lookup
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.checks.Libraries

/** The [parts] of the libraries that a design has, for the check of its schematic against them. */
internal class KnownParts(private val parts: PartLibraries) : Libraries {
    private val symbolLibraries = (parts.symbols.keys + parts.powers.keys).mapTo(HashSet()) { it.library }
    private val footprintLibraries = parts.footprints.keys.mapTo(HashSet()) { it.library }

    override val isWhole: Boolean get() = false

    override fun symbol(id: LibraryId): Lookup<LibrarySymbol> = found(parts.symbols[id] ?: parts.powers[id], id, symbolLibraries)

    override fun footprint(id: LibraryId): Lookup<Set<String>> = found(parts.footprints[id]?.padNumbers, id, footprintLibraries)

    private fun <T : Any> found(item: T?, id: LibraryId, libraries: Set<String>): Lookup<T> =
        item?.let { Lookup.Found(it) } ?: if (id.library in libraries) Lookup.NoItem else Lookup.NoLibrary

    /** Whether a check against [other] would find the same. */
    fun isLike(other: KnownParts): Boolean {
        val others = other.parts
        return parts.symbols == others.symbols && parts.powers == others.powers && parts.footprints.keys == others.footprints.keys &&
            parts.footprints.all { (id, one) -> others.footprints[id].let { it === one || it?.padNumbers == one.padNumbers } }
    }
}
