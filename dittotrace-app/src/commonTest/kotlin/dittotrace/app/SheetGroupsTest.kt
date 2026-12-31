package dittotrace.app

import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Group
import dittotrace.schematic.Schematic
import dittotrace.schematic.editing.GroupItems
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SheetGroupsTest {
    private val document = DesignType.untitled()
    private val tools = document.sheetTools
    private val open: OpenSchematic get() = document.sheets.nets!!
    private val sheet get() = open.schematic.hierarchy.places.first().path
    private val parts get() = open.parts.getValue(sheet)

    init {
        look()
        val lamp = PowerSymbols.of("Lamp").run {
            copy(power = null, fields = fields.map { if (it.kind == FieldKind.REFERENCE) it.withText("H") else it })
        }
        tools.take(SheetKind.PART)
        tools.adder.libraries = PartLibraries(mapOf(lamp.id to lamp), emptyMap())
        tools.adder.choose(lamp.id)
        tools.adder.start()
        for (x in 1..4) {
            Point(x * WIDE, 0).let {
                tools.hover(it)
                tools.press(it, Pressing(adds = false, next = false))
            }
        }
        tools.putAway()
        look()
    }

    @Test
    fun aGroupMadeWithTheKeysIsARowWithItsPartsAndCanBeNamedAndTakenApart() {
        choose("H3", "H1")
        press("Group")
        look()
        val group = open.groups.getValue(sheet).single()
        assertTrue(group.key.item in tools.choice.items, "It is chosen, so that F2 names it")
        assertEquals(listOf("Group", "H1", "H3"), rows(group))
        tools.rows.name(group.key, "Lights")
        look()
        assertEquals(listOf("Lights", "H1", "H3"), rows(open.groups.getValue(sheet).single()))
        press("Group")
        assertEquals("They are a group already", tools.choice.refusal)
        press("Ungroup")
        look()
        assertTrue(open.groups.getValue(sheet).isEmpty())
        assertEquals(4, parts.size)
        press("Ungroup")
        assertEquals("Select a group first", tools.choice.refusal)
        repeat(3) { document.undo.undo() }
        assertTrue(schematic().fileAt(schematic().hierarchy.places.first())!!.items.items.none { it is Group })
    }

    @Test
    fun onePartIsNoGroup() {
        choose("H1")
        press("Group")
        assertEquals("Select two or more things first", tools.choice.refusal)
    }

    @Test
    fun aGroupWithinAnotherIsARowInThat() {
        choose("H1", "H2")
        press("Group")
        look()
        val inner = open.groups.getValue(sheet).single().key.item
        val path = open.schematic.hierarchy.places.first().file!!
        val outer = GroupItems(path, setOf(inner, parts.last().key.item), Uuid.random(), "All").applyTo(schematic())
        tools.choice.keep("Group", assertIs<Outcome.Done<Schematic>>(outer).design)
        look()
        val group = open.groups.getValue(sheet).single()
        assertEquals(listOf("All", "Group", "H4"), rows(group))
        assertEquals("3", groupRows(group, 0, emptySet()).single().detail)
        assertEquals(5, open.wholeGroup(group.key).size)
    }

    @Test
    fun oneRowTakenOutOfAChosenGroupLeavesNoneOfItHalfChosen() {
        choose("H1", "H2")
        press("Group")
        look()
        val group = open.groups.getValue(sheet).single().key
        val (first, second, third) = parts.map { it.key }
        val all = setOf<Any>(group, first, second, third)
        assertEquals(setOf<Any>(third), open.withoutLeft(all - group, all))
        assertEquals(setOf<Any>(second, third), open.withoutLeft(all - first, all))
        assertEquals(setOf<Any>(first), open.withoutLeft(setOf(first), all), "A plain press chooses that row alone")
    }

    @Test
    fun partsStandByTypeUntilThatIsSwitchedOff() {
        val wishes = Wishes()
        assertTrue(wishes.groupsByType)
        wishes.groupsByType = false
        assertEquals(false, wishes.groupsByType)
        assertNull(tools.choice.refusal)
    }

    private fun rows(group: SheetGroup) = groupRows(group, 0, setOf(group.key)).map { it.name }

    private fun choose(vararg names: String) = tools.choice.choose(parts.filter { it.reference in names }.mapTo(HashSet()) { it.key.item })

    private fun press(key: String) = tools.keyActions.single { it.title == key }.also { assertTrue(it.enabled()) }.run()

    private fun schematic(): Schematic = document.project.loadSchematic()!!

    private fun look() {
        val open = OpenSchematic.of(document.project)!!
        document.sheets.nets = open
        document.sheets.read = open.sheet(open.placeShown(document.sheets)!!.path)
        document.sheets.trial = null
    }

    private companion object {
        const val WIDE = 20 * PITCH
    }
}
