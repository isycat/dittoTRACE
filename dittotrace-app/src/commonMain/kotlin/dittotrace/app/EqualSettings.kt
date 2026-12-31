package dittotrace.app

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Kind
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.SwitchRow
import dittotrace.nets.EqualLengths
import dittotrace.painting.FlatEye
import kotlin.math.roundToInt

/** How equally long the nets of the group [of] are to be. */
@Composable
internal fun GroupLengths(rules: RulesDocument, of: NetGroup, onSet: (EqualLengths) -> Unit) {
    val equal = of.group.equalLengths
    Section("Lengths", rules.showsLengths, { rules.showsLengths = it }, summary = equal.summary) {
        PropertyRows {
            LimitRow("Equal within", equal.all, equal.isInTime) { onSet(equal.copy(all = it)) }
            LimitRow("Inside a pair", equal.inPairs, equal.isInTime) { onSet(equal.copy(inPairs = it)) }
            PropertyRow("By") {
                // Without the profile of its tracks nothing is known of how fast a net is.
                val hasDelays = equal.isInTime || of.sizes.tuningProfile.isNotEmpty()
                val delay = Choice(true, "Delay", enabled = hasDelays, tip = if (hasDelays) "" else "No tuning profile")
                PanelChoice(listOf(Choice(false, "Length"), delay), equal.isInTime) { onSet(equal.copy(isInTime = it)) }
            }
            SwitchRow("Follow through resistors", equal.followsChains, { onSet(equal.copy(followsChains = it)) })
        }
    }
}

/** A row for a [limit], which can be off. */
@Composable
private fun LimitRow(name: String, limit: EqualLengths.Limit, isInTime: Boolean, onSet: (EqualLengths.Limit) -> Unit) = SwitchRow(
    name,
    limit.isOn,
    { onSet(limit.copy(isOn = it)) },
    value = {
        val unit = if (isInTime) AS_IN_PS else FlatEye.BOARD_UNITS
        NumberField(
            (if (isInTime) limit.delay else limit.length) / unit,
            { typed ->
                val amount = (typed * unit).roundToInt()
                if (amount > 0) onSet(if (isInTime) limit.copy(delay = amount) else limit.copy(length = amount))
            },
            name,
            Modifier.weight(1f).padding(end = 2.dp),
            unit = if (isInTime) PICOSECONDS else Measure.Millimetres,
            step = LIMIT_STEP,
            decimals = LIMIT_DECIMALS,
            enabled = limit.isOn,
        )
    },
)

private val PICOSECONDS = Measure("ps", Kind.Time, 1e-12)
private const val AS_IN_PS = 1e6
private const val LIMIT_STEP = 0.05
private const val LIMIT_DECIMALS = 4
