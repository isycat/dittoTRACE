package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Edge
import dittotrace.board.lengths.EqualNet
import dittotrace.board.lengths.EqualNets
import dittotrace.board.lengths.equalNets
import dittotrace.nets.EqualLengths
import dittotrace.nets.NetClass
import dittotrace.painting.FlatEye
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

/** The net groups of the board of [document] whose nets are to be equally long. */
internal class EqualGroups(private val document: DesignDocument) {
    /** Those of the board as it was read last, with how long each net is. */
    var all: List<EqualNets> by mutableStateOf(emptyList())
        private set

    suspend fun read(open: OpenBoard) {
        val isAny = RulesEdits(document).classes.classes.values.any { it.equalLengths.within != null }
        all = if (isAny) withContext(Background) { open.equalNets() } else emptyList()
    }

    /** Whether the right column shows how long the nets of a group are: while they are chosen, or some of them. */
    val shown: NetClass?
        get() {
            val nets = document.tools.choice.nets
            val fault = document.problems.chosen?.unequal
            // What a problem is about can be chosen in its own panel.
            val isOfProblem = fault != null && nets.all { it == fault.longest.net || it == fault.shortest.net }
            if (nets.isEmpty() || isOfProblem || !document.tools.isFree) return null
            return document.openBoard?.equalGroupOf(nets)?.takeIf { it.equalLengths.within != null }
        }

    /** Whether the right column shows such a group, a problem of one, the tool for it, or what a track of it may come to. */
    val isWide: Boolean
        get() = document.tools.run {
            val sketch = route?.sketch
            job is EqualJob || (sketch != null && sketch.count == 1 && ofNet(sketch.net) != null) ||
                (job == null && (shown != null || document.problems.chosen?.unequal != null))
        }

    /** The group that is looked at as a whole: all of it is chosen. */
    private val whole: EqualNets?
        get() = shown?.let { of(it.name) }?.takeIf { group -> document.tools.choice.nets.containsAll(group.nets.map { it.net }) }

    /** The nets that keep the colours of their layers while all else is darker: those of the group that is looked at. */
    val clear: Set<Int>
        get() {
            val job = document.tools.job
            val fault = document.problems.chosen?.unequal
            val group = when {
                job is EqualJob -> of(job.group.name)
                job != null -> null
                fault != null && shown == null && document.tools.route == null -> of(fault.group)
                    ?: return setOf(fault.longest.net, fault.shortest.net)
                else -> whole
            }
            return group?.nets?.mapTo(HashSet()) { it.net }.orEmpty()
        }

    /** Which nets are lit where [chosen] are: those that get waves, and none where the whole group stands out by itself. */
    fun litOf(chosen: Set<Int>): Set<Int> {
        val job = document.tools.job
        return if (job is EqualJob) job.lit else chosen.takeIf { whole == null || !document.sight.showing.dims }.orEmpty()
    }

    fun of(name: String): EqualNets? = all.find { it.group == name }

    fun ofNet(net: Int): EqualNets? = all.find { group -> group.nets.any { it.net == net } }
}

/** The right column is wider while it is about lengths that are to be equal, unless the person has sized it. */
internal class EqualWidth(private val groups: EqualGroups) : AbstractMap<Edge, Dp>() {
    override val entries: Set<Map.Entry<Edge, Dp>> get() = if (groups.isWide) WIDE.entries else emptySet()

    private companion object {
        val WIDE = mapOf(Edge.Right to 320.dp)
    }
}

internal fun OpenBoard.equalNets(): List<EqualNets> = nets.equalNets(rules.facts)

/** The one group of the rules that all of [nets] go by, where that asks for equal lengths. */
internal fun OpenBoard.equalGroupOf(nets: Set<Int>): NetClass? =
    nets.map { rules.facts.netClass(it).classes.first() }.distinctBy { it.name }.singleOrNull()?.takeIf {
        !it.isDefault &&
            it.equalLengths.isOn
    }

/** Says what nets that may differ by [within] come to: lengths, or delays where it [isInTime]. */
internal class EqualWords(private val within: Int, private val isInTime: Boolean) {
    private val unit = if (isInTime) AS_IN_PS else FlatEye.BOARD_UNITS

    /** Where little is allowed, tenths don't tell it from what is there. */
    private val parts = if (within < unit * COARSE) HUNDREDTHS else TENTHS

    private fun number(amount: Double): String {
        val whole = (amount / unit * parts).roundToLong()
        return "${whole / parts}.${(whole % parts).toString().padStart(if (parts == TENTHS) 1 else 2, '0')}"
    }

    private val symbol = if (isInTime) "ps" else "mm"

    operator fun invoke(amount: Double): String = "${number(amount)} $symbol"

    /** What is allowed, as "0.5 mm". */
    val allowed: String = "${within / unit}".removeSuffix(".0") + " $symbol"

    fun span(range: ClosedFloatingPointRange<Double>): String = "${number(range.start)} to ${this(range.endInclusive)}"

    /** Whether [amount] is more than what is written as nothing. */
    fun tells(amount: Double): Boolean = (amount / unit * parts).roundToLong() > 0

    private companion object {
        const val AS_IN_PS = 1e6
        const val COARSE = 0.5
        const val TENTHS = 10
        const val HUNDREDTHS = 100
    }
}

internal val EqualNets.words: EqualWords get() = EqualWords(within, rule.isInTime)

/** What a group asks for while its settings are folded. */
internal val EqualLengths.summary: String
    get() {
        val (all, pairs) = within to withinPairs
        return when {
            all != null -> "Equal within ${EqualWords(all, isInTime).allowed}"
            pairs != null -> "Inside a pair ${EqualWords(pairs, isInTime).allowed}"
            else -> ""
        }
    }

/** The rule of a group in a row, as "QSPI, within 0.5 mm". */
internal fun ruleInWords(group: String, within: Int, isInTime: Boolean) = "$group, within ${EqualWords(within, isInTime).allowed}"

/** How long [net] is, or that it isn't routed yet. */
internal fun EqualNets.lengthOf(net: EqualNet): String = net.amount?.let { words(it) } ?: "unrouted"

internal fun EqualNets.isShort(net: EqualNet): Boolean = words.tells(shortageOf(net))

/** How many are as long as they are to be, as "5 of 6 equal". */
internal val EqualNets.countInWords: String get() = "${nets.count { it.isWhole && !isShort(it) }} of ${nets.size} equal"

internal val EqualNet.title: String get() = name.removePrefix("/")
