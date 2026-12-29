package dittotrace.app

import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.FloatingMenu
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibraryItem
import dittotrace.schematic.LibraryPin
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.SymbolOrientation
import dittotrace.schematic.checks.SymbolFault
import dittotrace.schematic.checks.faults
import dittotrace.schematic.editing.withPinUnstacked
import dittotrace.schematic.editing.withPinsStacked

/** The texts of a symbol that can be shown again after they were deleted, and what that is called. */
private val HIDDEN = listOf(FieldKind.REFERENCE to "Show the letter", FieldKind.VALUE to "Show the name")

/** The menus over the symbol of the part in [document], and that which a right press opens on it. */
internal class SymbolMenus(private val document: PartDocument, private val tools: SymbolTools) {
    fun overView(): List<FloatingMenu> = listOf(
        FloatingMenu("Add", ToolIcons.Add, entries = ::add),
        FloatingMenu("Arrange", DittoIcons.GridView) { arrange() + listOf(MenuLine, grid()) },
        FloatingMenu("Check", TraceIcons.Rules, entries = ::check),
    )

    fun onChosen(): List<MenuEntry> = arrange() + MenuLine + tools.copying.onChosen(tools::keysOf) +
        MenuItem("Delete", DittoIcons.Delete, tools.keysOf("delete"), deletes = true) { tools.delete() }

    /** What the eye opens. */
    fun view(): List<MenuEntry> {
        val symbol = document.symbol
        return listOf(
            MenuItem("Pin names", checked = symbol.showsPinNames) {
                document.change("Pin names", symbol.copy(showsPinNames = !symbol.showsPinNames))
            },
            MenuItem("Pin numbers", checked = symbol.showsPinNumbers) {
                document.change("Pin numbers", symbol.copy(showsPinNumbers = !symbol.showsPinNumbers))
            },
            MenuLine,
            MenuItem("Show all of it") { tools.sight.eye = null },
        )
    }

    private fun add(): List<MenuEntry> =
        SymbolPen.entries.map { kind -> MenuItem(kind.title, kind.icon, tools.keysOf(kind).firstOrNull().orEmpty()) { tools.take(kind) } } +
            HIDDEN.mapNotNull { (kind, name) ->
                val field = document.symbol.field(kind)?.takeIf { !it.isVisible } ?: return@mapNotNull null
                MenuItem(name, SymbolIcons.Words) {
                    val fields = document.symbol.fields.map { if (it === field) it.copy(isVisible = true) else it }
                    document.change(name, document.symbol.copy(fields = fields))
                }
            }

    private fun arrange(): List<MenuEntry> {
        val stacked = document.symbol.withPinsStacked(tools.chosen.filterTo(HashSet()) { it >= 0 })
        val unstacked = tools.chosen.singleOrNull()?.takeIf { it >= 0 }?.let(document.symbol::withPinUnstacked)
        return listOf(
            turning("Turn", "turn", SymbolOrientation.TURN_90),
            turning("Mirror", "mirror", SymbolOrientation.MIRROR_Y),
            MenuLine,
            MenuItem("Stack the pins", enabled = stacked != null, why = "Choose pins that are at one place") {
                stacked?.let { document.change("Stack the pins", it) }
            },
            MenuItem("Take the stack apart", enabled = unstacked != null, why = "Choose a pin with several numbers") {
                unstacked?.let { document.change("Take the stack apart", it) }
            },
        )
    }

    private fun turning(name: String, key: String, turn: SymbolOrientation) = MenuItem(
        name,
        if (turn == SymbolOrientation.TURN_90) TraceIcons.Turn else SheetIcons.Mirror,
        tools.keysOf(key),
        enabled = tools.chosen.isNotEmpty(),
        why = "Nothing is chosen",
    ) { tools.turn(turn, name) }

    private fun grid() = MenuItem("Grid", submenu = {
        STEPS.map { step -> MenuItem(millimetres(step), checked = tools.step == step) { tools.step = step } }
    })

    /** Each fault that the symbol has. One is chosen with what is wrong. */
    private fun check(): List<MenuEntry> {
        val symbol = document.symbol
        val faults = symbol.faults()
        if (faults.isEmpty()) return listOf(MenuItem("No problems found", DittoIcons.Check, enabled = false))
        return faults.map { fault -> MenuItem(fault.inWords(), DittoIcons.Warning) { choose(symbol, fault.items()) } }
    }

    private fun choose(symbol: LibrarySymbol, items: List<LibraryItem>) {
        val places = items.map(symbol.items::indexOf).filter { it >= 0 }
        places.firstOrNull()?.let { tools.unit = maxOf(symbol.items[it].unit, 1) }
        tools.chosen = places.toSet()
    }

    private companion object {
        val STEPS = listOf(PITCH * 2, PITCH, PITCH / 2, PITCH / 5)
    }
}

private fun SymbolFault.items(): List<LibraryItem> = when (this) {
    is SymbolFault.PinsOfOneNumber -> listOf(first, second)
    is SymbolFault.PowerPinType -> listOf(pin)
    is SymbolFault.HiddenPinOfPower -> listOf(pin)
    is SymbolFault.HiddenPowerPin -> listOf(pin)
    is SymbolFault.PinOffGrid -> listOf(pin)
    is SymbolFault.EmptyGraphic -> listOf(graphic)
    else -> emptyList()
}

private val LibraryPin.words get() = "Pin $number"

private fun SymbolFault.inWords(): String = when (this) {
    SymbolFault.NoReference -> "The part has no letter"
    is SymbolFault.NumberedReference -> "The letter $reference ends in a number"
    is SymbolFault.PinsOfOneNumber -> "Two pins have the number $number"
    is SymbolFault.PowerUnits -> "A symbol for power has $count units"
    is SymbolFault.PowerPins -> "A symbol for power has $count pins"
    is SymbolFault.PowerPinType -> "${pin.words} of a symbol for power is not Power in"
    is SymbolFault.HiddenPinOfPower -> "${pin.words} of a symbol for power is hidden"
    is SymbolFault.HiddenPowerPin -> "${pin.words} takes power, but is hidden"
    is SymbolFault.PinOffGrid -> "${pin.words} is off the grid"
    is SymbolFault.EmptyGraphic -> "Something drawn has no size"
}
