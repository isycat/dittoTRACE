package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.checks.FootprintLibraries
import dittotrace.board.checks.Violation
import dittotrace.board.find
import dittotrace.board.rules.BoardCheck
import dittotrace.model.LibraryId
import dittotrace.model.Lookup

/** The [footprints] of the libraries that a design has, for the check of its boards against them. */
internal class KnownFootprints(private val footprints: Map<LibraryId, Footprint>) : FootprintLibraries {
    private val libraries = footprints.keys.mapTo(HashSet()) { it.library }

    override fun find(id: LibraryId): Lookup<Footprint> =
        footprints[id]?.let { Lookup.Found(it) } ?: if (id.library in libraries) Lookup.NoItem else Lookup.NoLibrary

    /** Whether [fault] is that a footprint on [board] is of a library that isn't here at all, so that there is nothing to compare. */
    fun lacksLibraryOf(fault: Violation, board: Board): Boolean = fault.check == BoardCheck.NOT_IN_LIBRARY &&
        fault.items.any { key -> (board.items.find(key) as? Footprint)?.let { it.source.library !in libraries } == true }
}
