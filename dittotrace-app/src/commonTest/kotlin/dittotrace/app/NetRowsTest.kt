package dittotrace.app

import dittotrace.board.Net
import dittotrace.board.lengths.NetState
import dittotrace.board.lengths.RouteLength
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
    fun netsWithANameOfTheirOwnComeFirst() {
        val nets = listOf(net("Net-(D1-A)"), net("ROW1"), net("/Power/Net-(D2-A)"), net("CLM1"))
        assertEquals(listOf("CLM1", "ROW1", "Power/Net-(D2-A)", "Net-(D1-A)"), names(nets, toRoute = false))
    }

    @Test
    fun itsPadsAreStillThereToRoute() {
        val nets = listOf(net("GND"), net("unconnected-(U1-GP1-Pad2)", missing = 1))
        assertEquals(listOf("unconnected-(U1-GP1-Pad2)"), names(nets, toRoute = true))
    }
}
