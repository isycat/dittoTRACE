package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dittotrace.board.Footprint
import dittotrace.schematic.Symbol

/** What opens a part to be changed: its symbol from the schematic, its footprint from the board. */
internal const val EDIT_PART = "Edit part"

/** What opens the footprint of a pad's part. */
internal const val OPEN_FOOTPRINT = "Open footprint"

/** Opens the footprint of the part that is chosen, but for a bare hole, whose panel has all there is to it. */
internal fun DesignDocument.openChosenFootprint() {
    footprintWanted = tools.edits.part?.takeIf { !it.isHole }
}

/** Opens the footprint that was asked for on the board of [document]. */
@Composable
internal fun FootprintOpened(document: DesignDocument) {
    val part = document.footprintWanted ?: return
    LaunchedEffect(part) {
        try {
            document.openFootprint(part)
        } finally {
            document.footprintWanted = null
        }
    }
}

/** Opens the footprint of [part] in a tab of its own, with the symbol that the sheets have for it. */
private suspend fun DesignDocument.openFootprint(part: Footprint) {
    val symbol = part.origin.path.steps.lastOrNull()
    val placed = project.loadSchematic()?.files?.values.orEmpty().firstNotNullOfOrNull { file ->
        file.items.items.filterIsInstance<Symbol>().find { it.id == symbol }?.let { file.librarySymbol(it)?.asOn(it) }
    }
    PartDocument.openFootprint(this, part.source, placed)
}
