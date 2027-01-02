package dittotrace.app

import dittotrace.board.Net
import dittotrace.board.lengths.NetState
import dittotrace.board.lengths.RouteLength
import dittotrace.nets.NetClass
import kotlin.test.Test
import kotlin.test.assertEquals

class NetRowsTest {
    private var last = 0

    private fun net(name: String, missing: Int = 0) = NetState(++last, Net(name), "Default", 2, missing, RouteLength())

    private fun names(nets: List<NetState>, toRoute: Boolean, search: String = "") = netRows(nets, toRoute, search).map { it.name }

    @Test
    fun aPinThatGoesNowhereIsNoNetToList() {
        val nets = listOf(net("GND"), net("unconnected-(U1-GP1-Pad2)"), net("/Power/unconnected-(U2-EN-Pad3)"))
        assertEquals(listOf("GND"), names(nets, toRoute = false))
        assertEquals(emptyList(), names(nets, toRoute = false, search = "U1"))
    }

    @Test
    fun netsWithoutANameOfTheirOwnAreTogetherInTheLastRow() {
        val nets = listOf(net("Net-(D1-A)", missing = 2), net("ROW1"), net("/Power/Net-(D2-A)", missing = 1), net("CLM1"))
        fun rows(toRoute: Boolean, search: String = "", vararg unfolded: NetRow) =
            netRows(nets, toRoute, search, unfolded.toSet()).map { it.name to it.detail }
        assertEquals(listOf("CLM1" to "0.0 mm", "ROW1" to "0.0 mm", "Unnamed" to "2 nets"), rows(toRoute = false))
        assertEquals(listOf("Unnamed" to "3 lines"), rows(toRoute = true))
        val open = listOf("Unnamed" to "3 lines", "Power/Net-(D2-A)" to "1 line", "Net-(D1-A)" to "2 lines")
        assertEquals(open, rows(toRoute = true, unfolded = arrayOf(NetRow.Unnamed)))
        assertEquals(listOf("Unnamed" to "1 net", "Net-(D1-A)" to "to route"), rows(toRoute = false, search = "d1"))
    }

    @Test
    fun itsPadsAreStillThereToRoute() {
        val nets = listOf(net("GND"), net("unconnected-(U1-GP1-Pad2)", missing = 1))
        assertEquals(listOf("Unnamed" to "1 line"), netRows(nets, toRoute = true, "").map { it.name to it.detail })
    }

    @Test
    fun groupsOfTheRulesStandFirst() {
        val nets = listOf(net("GND"), net("/SD0", missing = 1), net("/SD1"), net("A1"), net("A2"))
        val groups =
            listOf(
                NetGroup(NetClass("Data"), NetClass("Data"), listOf("/SD0", "/SD1")),
                NetGroup(NetClass("Empty"), NetClass("Empty"), emptyList()),
            )
        fun rows(toRoute: Boolean, vararg unfolded: NetRow) = netRows(nets, toRoute, "", unfolded.toSet(), groups).map {
            it.name to
                it.detail
        }
        assertEquals(listOf("Data" to "2 nets", "A" to "2 nets", "GND" to "0.0 mm"), rows(toRoute = false))
        assertEquals(listOf("Data" to "1 line", "SD0" to "1 line"), rows(toRoute = true, NetRow.OfRules("Data")))
    }

    @Test
    fun aGroupThatIsLitStandsForItsNets() {
        val nets = listOf(net("/SD0"), net("/SD1"), net("GND"))
        val data = NetRow.OfRules("Data")
        val (sd0, sd1) = NetRow.One("/SD0") to NetRow.One("/SD1")
        val rows = netRows(nets, false, "", setOf(data), listOf(NetGroup(NetClass("Data"), NetClass("Data"), listOf("/SD0", "/SD1"))))
        fun lit(chosen: Set<String>, pressed: Set<NetRow> = emptySet()) = litRows(
            rows,
            NetPicks(chosen, chosen, { row -> if (row is NetRow.One) setOf(row.name) else setOf("/SD0", "/SD1") }) {},
            pressed,
        )
        assertEquals(setOf<NetRow>(data, NetRow.One("GND")), lit(setOf("/SD0", "/SD1", "GND")))
        assertEquals(setOf<NetRow>(sd1), lit(setOf("/SD1"), pressed = setOf(data)))
        // Each pressed by itself, they are lit by themselves.
        assertEquals(setOf<NetRow>(sd0, sd1), lit(setOf("/SD0", "/SD1"), pressed = setOf(sd0, sd1)))
        assertEquals(emptySet(), lit(emptySet(), pressed = setOf(data)))
    }

    @Test
    fun aGroupIsFoundByItsNameWithAllItsNets() {
        val groups = listOf(NetGroup(NetClass("Data"), NetClass("Data"), listOf("/SD0", "/SD1")))
        fun rows(search: String) = netRows(listOf("/SD0", "/SD1", "GND"), search, emptySet(), groups).map { it.name }
        assertEquals(listOf("Data", "GND"), rows(""))
        assertEquals(listOf("Data", "SD0", "SD1"), rows("dat"))
        assertEquals(listOf("Data", "SD1"), rows("d1"))
    }
}
