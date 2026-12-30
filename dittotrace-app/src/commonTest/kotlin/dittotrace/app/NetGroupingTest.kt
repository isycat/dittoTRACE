package dittotrace.app

import dittotrace.files.netClasses
import dittotrace.files.toJson
import dittotrace.nets.NetClass
import dittotrace.nets.NetClasses
import dittotrace.nets.NetPattern
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetGroupingTest {
    private val all = listOf("/SD0", "/SD1", "/SD10", "GND", "+3.3V", "+3x3V", "A*", "AB", "Net-(D1-A)")

    private fun of(vararg patterns: Pair<String, String>) = patterns.fold(NetClasses()) { classes, (pattern, name) ->
        val known = if (name in classes.classes) classes else classes.with(NetClass(name, priority = classes.classes.size))
        known.copy(patterns = known.patterns + NetPattern(pattern, name))
    }

    private fun NetClasses.nets(name: String) = NetGroups.of(this, all).first { it.group.name == name }.nets

    private fun NetClasses.saved() = netClasses(toJson())

    @Test
    fun chosenNetsMakeAGroup() {
        val classes = NetClasses().grouped(setOf("/SD0", "Net-(D1-A)"), all).saved()
        assertEquals(listOf("/SD0", "Net-(D1-A)"), classes.nets("Group"))
        assertEquals(listOf("/SD0", "Net-(D1-A)"), classes.patterns.map { it.pattern })
    }

    @Test
    fun aStarInANameIsNoPattern() {
        val classes = NetClasses().grouped(setOf("A*"), all).saved()
        assertEquals(listOf("A*"), classes.nets("Group"))
        assertEquals(listOf("A*"), classes.grouped(setOf("A*"), all).nets("Group 2"))
        assertEquals(1, classes.grouped(setOf("A*"), all).patterns.size)
    }

    @Test
    fun aNetIsInTheGroupItWasLastPutIn() {
        val classes = of("GND" to "Power", "/SD0" to "Data", "/SD1" to "Data").grouped(setOf("GND", "/SD0"), all)
        assertEquals(listOf("/SD1"), classes.nets("Data"))
        assertEquals(emptyList(), classes.nets("Power"))
        assertEquals(listOf("/SD1", "GND", "/SD0"), classes.patterns.map { it.pattern })
        assertEquals(listOf("Power", "Data", "Group"), classes.classes.values.sortedWith(NetGroups.order).map { it.name })
    }

    @Test
    fun aNewGroupComesBeforeThoseThatStillHaveItsNets() {
        val classes = of("GND" to "Power", "/SD*" to "Data", "AB" to "Other").grouped(setOf("/SD0"), all).saved()
        assertEquals(listOf("/SD0"), classes.nets("Group"))
        assertEquals(listOf("/SD1", "/SD10"), classes.nets("Data"))
        assertEquals(listOf("Power", "Group", "Data", "Other"), classes.classes.values.sortedWith(NetGroups.order).map { it.name })
    }

    @Test
    fun aPatternBecomesTheNamesOfTheNetsThatStay() {
        val classes = of("/SD*" to "Data", "GND" to "Data").leftBy(mapOf("/SD1" to "Data"), all)
        assertEquals(listOf("/SD0", "/SD10", "GND"), classes.patterns.map { it.pattern })
        assertTrue("/SD1" !in classes.nets("Data"))
    }

    @Test
    fun groupsAreMadeAndTakenApartInOneStepEach() {
        val document = SmallDesign.document()
        var chosen = setOf("/A", "/B")
        var why: String? = null
        val grouping = NetGrouping(document, { document.board }, { listOf("/A", "/B", "/C") }, { chosen }) { why = it }
        fun groups() = RulesEdits(document, null).classes.let { classes -> classes.classes.keys to classes.patterns.map { it.pattern } }
        grouping.ungroup()
        assertEquals("Select nets of a net group first", why)
        grouping.group()
        assertEquals(setOf("Group") to listOf("/A", "/B"), groups())
        assertEquals("They are a net group already", grouping.whyNotGroup)
        grouping.rename("Group", "Data")
        chosen = setOf("/B")
        grouping.ungroup()
        assertEquals(setOf("Data") to listOf("/A"), groups())
        document.undo.undo()
        assertEquals(setOf("Data") to listOf("/A", "/B"), groups())
        chosen = setOf("/A", "/B")
        grouping.ungroup()
        assertEquals(emptySet<String>() to emptyList<String>(), groups())
        assertNull(why)
    }

    @Test
    fun aLabelInTheSchematicHoldsItsNet() {
        val document = SmallDesign.document()
        val data = NetClasses().with(
            NetClass("Data"),
        ).copy(patterns = listOf(NetPattern("/B", "Data")), labels = mapOf("/A" to setOf("Data")))
        RulesEdits(document, null).change("Data", data)
        var chosen = setOf("/A")
        val grouping = NetGrouping(document, { null }, { listOf("/A", "/B", "/C") }, { chosen }) {}
        assertEquals("Its label in the schematic puts it in this group", grouping.whyNotUngroup)
        chosen = setOf("/A", "/B")
        assertNull(grouping.whyNotUngroup)
    }
}
