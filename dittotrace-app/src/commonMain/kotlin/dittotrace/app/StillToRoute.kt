package dittotrace.app

import dittotrace.autorouting.AutoRouteStatus
import dittotrace.board.lengths.NetState
import dittotrace.board.lengths.RouteLength

/** How many connections a net still misses while a run is under way, and how long its tracks are by then. */
internal class NetSoFar(val missing: Int, val length: Double)

/** The connections that a run has not made yet, and how far the [nets] are that it has changed. */
internal class StillToRoute(val links: List<MissingLink>, val nets: Map<Int, NetSoFar>) {
    /** The nets of [open] as they are by now. */
    fun netsOf(open: OpenBoard): List<NetState> = open.nets.nets.map { state ->
        val now = nets[state.net] ?: return@map state
        NetState(state.net, open.view.board.nets[state.net], state.netClass, state.pads, now.missing, RouteLength(now.length))
    }
}

/** Makes news of what a run on [open] tells. Each time only what changed since the last time is looked at again. */
internal class AutoReporter(private val open: OpenBoard) {
    private var facts = open.rules.facts
    private var nets = open.nets

    fun news(status: AutoRouteStatus): AutoNews {
        if (status.board !== facts.board) {
            facts = facts.after(status.board)
            nets = nets.after(facts)
        }
        val changed = nets.nets.filter { it !== open.nets[it.net] }.associate { it.net to NetSoFar(it.missing, it.length.total) }
        return status.newsSince(open.view.board, StillToRoute(facts.connectivity.value.missingLinks(), changed))
    }
}
