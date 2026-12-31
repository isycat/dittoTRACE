package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.files.readBoard
import dittotrace.board.rules.BoardFacts
import dittotrace.board.view.BoardTexts
import dittotrace.board.view.BoardView
import dittotrace.files.DesignBlockInfo
import dittotrace.files.readDesignBlockInfo
import dittotrace.geometry.Box
import dittotrace.model.LibraryId
import dittotrace.model.compareNatural
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.files.loadSchematicProject
import dittotrace.syntax.SyntaxError
import kotlin.math.roundToInt

/** A finished block of a library: a piece of a schematic, of a board or of both, from its [files] by their names. */
internal class PartBlock(val id: LibraryId, private val files: Map<String, ByteArray>) {
    private val info: DesignBlockInfo by lazy {
        files["${id.name}.json"]?.let { readable { readDesignBlockInfo(it) } } ?: DesignBlockInfo()
    }

    /** Its schematic, or null where it has none. */
    val schematic: Schematic? by lazy { readable { loadSchematicProject("${id.name}$SCHEMATIC", files::get)?.schematic } }

    /** Its board, or null where it has none. */
    val board: Board? by lazy { files["${id.name}$BOARD"]?.let { readable { readBoard(it).value } }?.takeIf { it.items.handles.any() } }

    /** Its board with what can be said of it. */
    val facts: BoardFacts? by lazy { board?.let { BoardFacts(BoardView(BoardTexts(it, ComputerClock))) } }

    private val partCount: Int
        get() = board?.all<Footprint>()?.count()
            ?: schematic?.files?.values.orEmpty().sumOf { file ->
                file.items.handles.count { at ->
                    (file.items[at] as? Symbol)?.let { file.symbols[it.libraryName]?.isPower != true } == true
                }
            }

    /** How many parts it has, and how large it is, as `11 parts, 22 × 15 mm`. */
    val inWords: String by lazy {
        val box = facts?.view?.boxOfAll
        listOfNotNull(many(partCount, "part"), box?.let { "${it.width.inMillimetres} × ${it.height.inMillimetres} mm" }).joinToString(", ")
    }

    /** Whether all [words] are in what it is called or said to be. */
    fun has(words: List<String>): Boolean = words.all { word ->
        listOf(id.name, info.description, info.keywords).any { it.contains(word, ignoreCase = true) }
    }

    companion object {
        /** What a library of blocks ends with. */
        const val LIBRARY = ".kicad_blocks"
        private const val DIRECTORY = ".kicad_block/"
        private const val SCHEMATIC = ".kicad_sch"
        private const val BOARD = ".kicad_pcb"
        private const val UNITS = 1_000_000.0

        private val Long.inMillimetres get() = (this / UNITS).roundToInt()

        /** Whether the file at [path] is one of a block. */
        fun isOfBlock(path: String): Boolean = DIRECTORY in path

        /** The path of the library that the block with the file at [path] is in. */
        fun libraryOf(path: String): String = path.substringBefore(DIRECTORY).substringBeforeLast('/', "")

        /** The blocks in [files], by their paths, in the libraries that [nameOf] says for the directories they are in. */
        fun read(files: Map<String, ByteArray>, nameOf: (path: String) -> String): Map<LibraryId, PartBlock> = files.keys
            .filter(::isOfBlock).groupBy { it.substringBefore(DIRECTORY) }.entries
            .associate { (start, paths) ->
                val id = LibraryId(nameOf(libraryOf(start)), start.substringAfterLast('/'))
                id to PartBlock(id, paths.associate { it.substringAfter(DIRECTORY) to files.getValue(it) })
            }

        /** Those of [blocks] in which all words of [text] are found, by their names. */
        fun search(blocks: Collection<PartBlock>, text: String): List<PartBlock> {
            val words = text.split(' ').filter { it.isNotEmpty() }
            return blocks.filter { it.has(words) }.sortedWith { a, b -> compareNatural(a.id.name, b.id.name) }
        }

        private fun <T> readable(read: () -> T): T? = try {
            read()
        } catch (_: SyntaxError) {
            null
        }
    }
}

/** The box around all that is on the board, or null where that is nothing. */
internal val BoardView.boxOfAll: Box?
    get() {
        var all = Box.EMPTY
        forEach { all = all.merged(it.box) }
        return all.takeIf { !it.isEmpty }
    }
