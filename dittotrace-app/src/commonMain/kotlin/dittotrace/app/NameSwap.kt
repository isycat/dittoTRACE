package dittotrace.app

import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Command
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.schematic.Group
import dittotrace.schematic.Label
import dittotrace.schematic.Schematic
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.SymbolOrientation
import dittotrace.schematic.TextOwner
import dittotrace.schematic.body
import dittotrace.schematic.editing.ChangeItems
import dittotrace.schematic.editing.withFieldsPlaced
import dittotrace.schematic.moved
import dittotrace.schematic.turned
import dittotrace.schematic.view.SheetView

/** A name that is carried over [another][target] one, each of which takes the place of the other when it is let go. */
internal class NameSwap(
    val target: Int,

    /** What the step is called that can be undone. */
    val title: String,

    /** What letting go does, in words. */
    val says: String,

    /** Swaps the two, or null where the other is locked. */
    val command: Command<Schematic>?,

    /** The sheet as it is after that. */
    val sheet: OpenSheet?,

    /** What is drawn at the place that the carried name comes from, and at that which it takes. Null where nothing is swapped. */
    val places: Pair<Box, Box>?,
)

/** Finds the names on [sheet] that the one of [handle] can be swapped with, while that is carried. */
internal class NameSwaps private constructor(private val sheet: OpenSheet, private val handle: Int, private val own: Label) {
    private val view get() = sheet.view
    private var last: NameSwap? = null

    /** What letting go at [pointer] swaps, or null where no other name is. */
    fun at(pointer: Point): NameSwap? {
        val target = view.hits(pointer).filter { isOther(it) && pointer in body(it) }.minByOrNull { body(it).run { width * height } }
        if (target != last?.target) last = target?.let(::swapWith)
        return last
    }

    private fun isOther(item: Int): Boolean {
        val label = view.file.items[item] as? Label ?: return false
        return item != handle && label.isName && label.text != own.text
    }

    private fun label(item: Int) = view.file.items[item] as Label

    private fun body(item: Int): Box = view.texts.body(label(item), view.place)

    private fun shown(label: Label) = view.texts.shown(label.text, TextOwner.OfLabel(view.place, label))

    private fun swapWith(target: Int): NameSwap {
        val other = label(target)
        val title = "Swap ${shown(own)} and ${shown(other)}"
        if (other.isLocked) return NameSwap(target, title, "${shown(other)} is locked", null, sheet, null)
        val command = swap(target, other)
        val now = (command?.applyTo(view.schematic) as? Outcome.Done)?.let { sheet.with(it.design) }
        val places = now?.view?.run { body(handle) to body(target) }?.let { (taken, left) -> left to taken }
        return NameSwap(target, title, "Swap with ${shown(other)}", command, now, places)
    }

    private fun SheetView.body(item: Int) = texts.body(file.items[item] as Label, place)

    private fun swap(target: Int, other: Label): ChangeItems? {
        val path = view.place.file ?: return null
        val changed = HashMap<Int, SchematicItem>()
        changed[handle] = own.inPlaceOf(other)
        changed[target] = other.inPlaceOf(own)
        // A group is of what is in a place, so it has the name that is there now.
        view.file.items.forEach { group, item ->
            if (item is Group && other.id in item.members) changed[group] = item.copy(members = item.members - other.id + own.id)
        }
        return ChangeItems(path, changed, Uuid.random())
    }

    /** This at the point that [other] names, to the same side of it. */
    private fun Label.inPlaceOf(other: Label): Label {
        val style = view.schematic.settings.style
        val there = moved(other.at - at)
        val turned = TURNS.map { there.turned(it, other.at, style) as Label }.first { it.spin == other.spin }
        return if (areFieldsAutoplaced) view.withFieldsPlaced(turned) else turned
    }

    companion object {
        /** The least change comes first, and a mirror before a turn, which would put what is under a name over it. */
        private val TURNS = (
            listOf(SymbolOrientation.TURN_0, SymbolOrientation.MIRROR_Y, SymbolOrientation.MIRROR_X) +
                SymbolOrientation.entries
            ).distinct()

        /** For what is chosen on [sheet], where that is [one][items] name. */
        fun of(sheet: OpenSheet, items: Set<Int>): NameSwaps? {
            val handle = items.singleOrNull() ?: return null
            val label = sheet.view.file.items.find(handle) as? Label ?: return null
            return if (label.isName) NameSwaps(sheet, handle, label) else null
        }

        /** Whether this names a net, and doesn't only say what holds for one. */
        private val Label.isName: Boolean get() = kind != Label.Kind.DIRECTIVE
    }
}
