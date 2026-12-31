package dittotrace.app

import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.Pad
import dittotrace.board.moved
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.schematic.LibraryGraphic
import dittotrace.schematic.LibraryItem
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.LibraryText
import dittotrace.schematic.LibraryTextBox
import dittotrace.schematic.SymbolOrientation
import dittotrace.schematic.editing.withUnits
import dittotrace.snapping.EvenGrid
import dittotrace.schematic.placed as movedBy

/** Copies what is chosen in a symbol, also into that of another part. */
internal class SymbolCopying(private val document: PartDocument, private val tools: SymbolTools) : Copying {
    private val symbol get() = document.symbol

    /** Where the pointer was last over the symbol. */
    var pointer: Point? = null

    override val canCopy get() = tools.pen == null && tools.chosen.any { it >= 0 }
    override val canPaste get() = tools.pen == null && Copies.ofSymbol != null

    override fun copy() {
        val places = tools.chosen.filter { it >= 0 }.sorted()
        val box = places.fold(Box.EMPTY) { all, each -> all.merged(symbol.boxOf(each)) }
        Copies.ofSymbol = places.map { symbol.items[it] } to box.center
    }

    override fun cut() {
        copy()
        tools.delete()
    }

    /** Pins whose number is taken get the next one that is free. */
    override fun paste() {
        val (items, middle) = Copies.ofSymbol ?: return
        val by = EvenGrid(Point(tools.step, tools.step)).nearest((pointer ?: middle) - middle)
        val taken = symbol.pins.mapTo(HashSet()) { it.number }
        val pasted = items.map { item ->
            val here = item.movedBy(SymbolOrientation.TURN_0, by).inUnit(if (item.unit == 0) 0 else tools.unit)
            if (here is LibraryPin) here.copy(number = freeNumber(here.number, taken)) else here
        }
        val before = symbol.items.size
        document.change("Paste", symbol.copy(items = symbol.items + pasted))
        tools.chosen = (before until before + pasted.size).toSet()
    }

    override fun chooseAll() {
        tools.putAway()
        tools.chosen = (symbol.itemsIn(tools.unit) + symbol.textsSeen()).toSet()
    }
}

/** Copies what is chosen in a footprint, also into that of another part. */
internal class FootprintCopying(private val document: PartDocument, private val tools: FootprintTools) : Copying {
    private val footprint get() = document.footprint

    /** Where the pointer was last over the footprint. */
    var pointer: Point? = null

    /** What of the chosen can be copied: not its name and value, as every footprint has its own. */
    private val chosen: List<BoardItem> get() = (footprint.pads + footprint.drawings).filter { it.id in tools.chosen }

    override val canCopy get() = tools.pen == null && chosen.isNotEmpty()
    override val canPaste get() = tools.pen == null && Copies.ofFootprint != null

    override fun copy() {
        Copies.ofFootprint = chosen to footprint.boxOf(chosen.mapTo(HashSet()) { it.id }).center
    }

    override fun cut() {
        copy()
        tools.delete()
    }

    /** Pads whose number is taken get the next one that is free. */
    override fun paste() {
        val (things, middle) = Copies.ofFootprint ?: return
        val by = EvenGrid(Point(tools.step, tools.step)).nearest((pointer ?: middle) - middle)
        val taken = footprint.pads.mapTo(HashSet()) { it.number }
        val pasted = things.mapNotNull { thing ->
            val here = thing.moved(by)?.asNew()
            if (here is Pad && here.number.isNotEmpty()) here.copy(number = freeNumber(here.number, taken)) else here
        }
        document.change("Paste", NewInFootprint.with(footprint, pasted))
        tools.chosen = pasted.mapTo(HashSet()) { it.id }
    }

    override fun chooseAll() {
        tools.putAway()
        tools.chosen = footprint.things.mapTo(HashSet()) { it.id }
    }
}

/** This with an id of its own, or null for what only one footprint can have. */
private fun BoardItem.asNew(): BoardItem? = when (this) {
    is Pad -> copy(id = Uuid.random(), pinName = "", pinType = "")
    is BoardShape -> copy(id = Uuid.random())
    is BoardText -> copy(id = Uuid.random())
    else -> null
}

/** This with so many units. New ones are drawn as the first, and their pins have the next free numbers, as no two units share a pin. */
internal fun LibrarySymbol.withNumberedUnits(count: Int): LibrarySymbol {
    val made = withUnits(count)
    val taken = pins.mapTo(HashSet()) { it.number }
    return made.copy(
        items = made.items.map { if (it is LibraryPin && it.unit > unitCount) it.copy(number = freeNumber(it.number, taken)) else it },
    )
}

/** [number], or where that is [taken] the next one after it that is not. It is taken from then on. */
internal fun freeNumber(number: String, taken: MutableSet<String>): String {
    val letters = number.dropLastWhile { it.isDigit() }
    val count = number.drop(letters.length).toIntOrNull() ?: 0
    val free = (sequenceOf(number) + generateSequence(count + 1) { it + 1 }.map { "$letters$it" }).first { it !in taken }
    taken += free
    return free
}

/** This as something of another [unit]. */
private fun LibraryItem.inUnit(unit: Int): LibraryItem = when (this) {
    is LibraryGraphic -> copy(unit = unit)
    is LibraryText -> copy(unit = unit)
    is LibraryTextBox -> copy(unit = unit)
    is LibraryPin -> copy(unit = unit)
}
