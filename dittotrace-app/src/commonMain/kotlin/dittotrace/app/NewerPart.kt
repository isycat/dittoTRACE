package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.FootprintDifference
import dittotrace.board.FootprintDifference.What
import dittotrace.board.Pad
import dittotrace.board.differences
import dittotrace.board.editing.FootprintExchange
import dittotrace.board.editing.exchangedFor
import dittotrace.board.project.BoardDefaults
import dittotrace.board.project.styledBy
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.model.compareNatural
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.boardSettings
import dittotrace.project.withBoards
import dittotrace.project.withSchematic
import dittotrace.schematic.FieldUpdate
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.SymbolParity
import dittotrace.schematic.editing.SymbolUpdate
import dittotrace.schematic.editing.UpdateSymbols

/** Parts of a design that a library has in another state: which, what is other, and what they would be. */
internal class NewerPart(
    val parts: List<String>,
    /** What the library calls them. */
    val name: String,
    /** What is other there. */
    val about: String,
    private val symbols: Map<String, Map<Int, LibrarySymbol>> = emptyMap(),
    private val footprints: Map<ProjectBoard, Map<Int, Footprint>> = emptyMap(),
    /** What brings the block that this is up to date, or null for parts. */
    private val block: BlockUpdater? = null,
) {
    val isBlock: Boolean get() = block != null

    val key: String get() = "$about $name $parts"

    /** The parts, and what they are where that is one. */
    val title: String get() = if (isBlock) {
        name
    } else if (parts.size == 1) {
        "${parts.single()}, $name"
    } else {
        inShort(parts)
    }

    companion object {
        /** All that is newer in [libraries] than in [project]. */
        fun of(project: Project, libraries: PartLibraries): List<NewerPart> =
            (project.loadSchematic()?.let { symbols(it, libraries) }.orEmpty() + footprints(project, libraries))
                .sortedWith { a, b -> compareNatural(a.parts.first(), b.parts.first()) } + blocks(project, libraries)

        /** The placed blocks that follow their library and are other there. */
        private fun blocks(project: Project, libraries: PartLibraries): List<NewerPart> = libraries.blocks.values.mapNotNull { block ->
            val updater = BlockUpdater(block, libraries.footprints)
            updater.changeIn(project)?.let { NewerPart(emptyList(), block.id.name, it, block = updater) }
        }.sortedWith { a, b -> compareNatural(a.name, b.name) }

        /** [project] with all of [chosen] as the libraries have it. */
        fun update(project: Project, chosen: List<NewerPart>): Project {
            val schematic = project.loadSchematic()
            val symbols = merged(chosen.map { it.symbols })
            val drawn = if (schematic == null || symbols.isEmpty()) {
                project
            } else {
                (UpdateSymbols(symbols, Uuid.random(), KEEPS_OWN).applyTo(schematic) as? Outcome.Done)?.let {
                    project.withSchematic(it.design)
                }
                    ?: project
            }
            val boards = merged(
                chosen.map {
                    it.footprints
                },
            ).filterKeys { !it.isLocked }.mapValues { (board, new) -> exchanged(project.readBoard(board), new) }
            val exchanged = if (boards.isEmpty()) drawn else drawn.withBoards(boards, filled = false)
            return chosen.mapNotNull { it.block }.fold(exchanged) { now, block -> block.update(now) }
        }

        private fun <K, T> merged(maps: List<Map<K, Map<Int, T>>>): Map<K, Map<Int, T>> =
            maps.flatMap { it.entries }.groupBy({ it.key }, { it.value }).mapValues { (_, all) ->
                all.fold(emptyMap()) { sum, each ->
                    sum +
                        each
                }
            }

        /** [board] with the footprints at the handles of [new] as those of a library are. */
        fun exchanged(board: Board, new: Map<Int, Footprint>): Board = board.edited {
            for ((handle, footprint) in new) {
                val old = get(handle) as? Footprint ?: continue
                set(handle, old.exchangedFor(footprint, KEEPS_TEXTS, board.layers.enabled.copper.size))
            }
        }

        private fun symbols(schematic: Schematic, libraries: PartLibraries): List<NewerPart> {
            val placed = PlacedSymbols(schematic)
            val found = LinkedHashMap<Pair<LibrarySymbol, String>, ArrayList<Placed>>()
            val names = placed.all.groupBy({ it.place.file to it.symbol.id }, { placed.reference(it, withUnit = false) })
            for ((path, file) in schematic.files) {
                file.items.forEach { handle, item ->
                    val copy = (item as? Symbol)?.let(file::librarySymbol) ?: return@forEach
                    val library = libraries.symbols[item.source]?.takeIf { it.unitCount >= copy.unitCount } ?: return@forEach
                    val about = changeOf(copy, library) ?: return@forEach
                    found.getOrPut(library to about) { ArrayList() } += Placed(path, handle, names[path to item.id].orEmpty())
                }
            }
            return found.map { (key, all) ->
                val (library, about) = key
                val handles = all.groupBy({ it.path }, { it.handle }).mapValues { (_, items) -> items.associateWith { library } }
                NewerPart(all.flatMap { it.names }.ordered(), library.name, about, symbols = handles)
            }.filter { it.parts.isNotEmpty() }
        }

        /** What is other in [library] than in the [copy] that a design has, or null where nothing is. */
        fun changeOf(copy: LibrarySymbol, library: LibrarySymbol): String? {
            if (SymbolParity().isSame(library, copy) && library.pinNames == copy.pinNames) return null
            return "Symbol changed" + changeOf(copy.pins, library.pins)?.let { ", $it" }.orEmpty()
        }

        /** The checks of the kernel take no notice of them, as in KiCad. */
        private val LibrarySymbol.pinNames get() = pins.mapTo(HashSet()) { Triple(it.unit, it.number, it.name) }

        private class Placed(val path: String, val handle: Int, val names: List<String>)

        private fun footprints(project: Project, libraries: PartLibraries): List<NewerPart> {
            val found = LinkedHashMap<Pair<Footprint, String>, ArrayList<Triple<ProjectBoard, Int, String>>>()
            for (board in project.head.boards) {
                val content = project.readBoard(board)
                val defaults = BoardDefaults.of(project.boardSettings(board))
                content.items.forEach { handle, item ->
                    val old = item as? Footprint ?: return@forEach
                    val library = libraries.footprints[old.source]?.inPlaceOf(old, content, defaults) ?: return@forEach
                    val about = changeOf(old, library, content) ?: return@forEach
                    found.getOrPut(library to about) { ArrayList() } += Triple(board, handle, old.reference)
                }
            }
            return found.map { (key, all) ->
                val (library, about) = key
                val handles = all.groupBy({ it.first }, { it.second }).mapValues { (_, items) -> items.associateWith { library } }
                NewerPart(all.map { it.third }.ordered(), library.source.name, about, footprints = handles)
            }
        }

        private fun List<String>.ordered() = distinct().sortedWith(::compareNatural)

        /** What is other in [library] than in [old], or null where nothing is. */
        private fun changeOf(old: Footprint, library: Footprint, board: Board): String? {
            val changes = changesOf(old, library, board)
            if (changes.isEmpty() || changes == listOf(NEW_MODEL)) return changes.firstOrNull()
            return "Footprint changed" + changes.first().takeIf { it != OTHER }?.let { ", ${it.lowercase()}" }.orEmpty()
        }

        /**
         * This footprint of a library as it comes to [board] in the place of [old]: with the looks that the board has for added parts by
         * its [defaults], unless [old] is as in the library still.
         */
        fun Footprint.inPlaceOf(old: Footprint, board: Board, defaults: BoardDefaults): Footprint =
            if (defaults.restyled.isEmpty() || changesOf(old, this, board).isEmpty()) this else styledBy(defaults)

        /** All that is other in [library] than in [old], what matters most first. */
        fun changesOf(old: Footprint, library: Footprint, board: Board): List<String> {
            val differences = old.differences(library, board.layers.enabled, withOverrides = false)
            val more = library.pads.size - old.pads.size
            val said = buildList {
                if (more > 0) add("${counted(more, "pad")} added")
                if (more < 0) add("${counted(-more, "pad")} removed")
                for ((what, word) in PADS) differences.padsWith(what).takeIf { it > 0 }?.let { add("${counted(it, "pad")} $word") }
                if (differences.any { it.what in DRAWINGS }) add("Redrawn")
                if (isEmpty() && differences.isNotEmpty()) add(OTHER)
                if (old.models.isEmpty() && library.models.isNotEmpty()) add(NEW_MODEL)
            }
            return said
        }

        private const val NEW_MODEL = "3D model added"
        private const val OTHER = "Other settings"

        private fun List<FootprintDifference>.padsWith(what: Set<What>) =
            filter { it.what in what }.distinctBy { (it.item as? Pad)?.id }.size

        /** What is other in the pins [new] than in [old], where that can be said shortly. */
        private fun changeOf(old: List<LibraryPin>, new: List<LibraryPin>): String? {
            val before = old.associateBy { it.unit to it.number }
            val now = new.associateBy { it.unit to it.number }
            val both = now.mapNotNull { (key, pin) -> before[key]?.let { it to pin } }
            fun changed(word: String, isOther: (LibraryPin, LibraryPin) -> Boolean) =
                said(both.filter { (a, b) -> isOther(a, b) }.map { it.second }, word)
            return said((now - before.keys).values.toList(), "added")
                ?: said((before - now.keys).values.toList(), "removed")
                ?: changed("renamed") { a, b -> a.name != b.name }
                ?: changed("moved") { a, b -> a.at != b.at || a.direction != b.direction }
                ?: changed("of another type") { a, b -> a.type != b.type }
        }

        private fun said(pins: List<LibraryPin>, word: String): String? = when (pins.size) {
            0 -> null
            1 -> "pin ${pins.single().number} $word"
            else -> "${pins.size} pins $word"
        }

        private fun counted(count: Int, thing: String) = if (count == 1) "1 $thing" else "$count ${thing}s"

        private val PADS = listOf(
            setOf(What.PAD_PLACE) to "moved",
            setOf(What.PAD_SIZE) to "of another size",
            setOf(What.PAD_NUMBER) to "renumbered",
            setOf(What.PAD_SHAPE, What.PAD_ROUNDING, What.PAD_CHAMFER, What.PAD_SLANT, What.PAD_PRIMITIVES) to "of another shape",
            setOf(What.PAD_DRILL_SHAPE, What.PAD_DRILL_SIZE) to "drilled otherwise",
            setOf(What.PAD_LAYERS, What.PAD_KIND) to "on other layers",
        )
        private val DRAWINGS = setOf(What.DRAWING, What.DRAWING_COUNT)

        /** The texts stay as they were placed on the board. */
        private val KEEPS_TEXTS = FootprintExchange(
            alignsPads = true,
            dropsExtraTexts = false,
            takesTextLayers = false,
            takesTextStyles = false,
            takesTextPlaces = false,
            takesTexts = false,
        )

        /** `R1 to R12` where no number is left out between them, else each, or how many there are. */
        internal fun inShort(names: List<String>): String {
            val letters = names.first().trimEnd { it.isDigit() }
            val numbers = names.mapNotNull { it.removePrefix(letters).toIntOrNull() }
            val isRun = numbers.size == names.size && numbers.size > 2 && numbers.last() - numbers.first() == numbers.size - 1
            return when {
                isRun -> "${names.first()} to ${names.last()}"
                names.size <= SHOWN -> names.joinToString(", ")
                else -> names.take(SHOWN - 1).joinToString(", ") + " and ${names.size - SHOWN + 1} more"
            }
        }

        private const val SHOWN = 4
    }
}

/** A part that is drawn anew keeps its own value, its other texts and where they are, and what it is left out of. */
internal val KEEPS_OWN = SymbolUpdate(FieldUpdate(text = false, visibility = false, look = false, places = false), attributes = false)
