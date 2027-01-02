package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Text
import dittotrace.board.checks.Violation
import dittotrace.board.lengths.EqualNet
import dittotrace.routing.TuneMode

internal val Violation.Unequal.words: EqualWords get() = EqualWords(within, isInTime)

/** By how much the nets differ, as "1.8 mm apart". */
internal val Violation.Unequal.apartInWords: String get() = "${words(apart)} apart"

/** What is known of nets that aren't as long as each other, and what helps. */
@Composable
internal fun UnequalRows(fault: Violation.Unequal, document: DesignDocument) {
    val words = fault.words
    PropertyRow("Apart") {
        MeasuredText(words(fault.apart), style = Ditto.type.body.copy(fontWeight = FontWeight.SemiBold), color = Ditto.colors.error)
    }
    PropertyRow("Allowed") { MeasuredText(words.allowed) }
    PropertyRow("Rule") {
        Text("${fault.group}, equal lengths", Modifier.weight(1f))
        Button("Rules", { document.showEqualRule(fault.group) }, kind = ButtonKind.Text)
    }
    @Composable
    fun NetRow(name: String, net: EqualNet) = PropertyRow(name) {
        Text("${net.title}, ${words(net.there)}", Modifier.weight(1f))
        Button("Select", { document.chooseNet(net.net) }, kind = ButtonKind.Text)
    }
    NetRow("Longest", fault.longest)
    NetRow("Shortest", fault.shortest)
    PropertyRow("Fix") {
        Text("Add ${words(fault.apart - fault.within)}", Modifier.weight(1f))
        Button("Match lengths", {
            document.matchEqual(setOf(fault.shortest.net), TuneMode.SKEW.takeIf { fault.isInPair })
        }, kind = ButtonKind.Text)
    }
}
