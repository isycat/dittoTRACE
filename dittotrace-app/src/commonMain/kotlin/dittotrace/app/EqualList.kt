package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.ContextMenu
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Text
import dittotrace.board.lengths.EqualNet
import dittotrace.board.lengths.EqualNets
import dittotrace.nets.NetClass

/** The panel of a [group] with how long its nets are, and [content] for them: by its colour, or by the [icon] of the tool it is there for. */
internal fun equalPanel(group: NetClass, icon: ImageVector? = null, content: @Composable () -> Unit) = PanelSpec(
    LENGTHS,
    group.name,
    onRename = null,
    icon = icon ?: TraceIcons.Swatch,
    iconColor = if (icon == null) group.ink else Color.Unspecified,
) { content() }

/** What the right column holds while nets of a group are chosen that are to be equally long. */
internal fun equalPanels(document: DesignDocument): List<PanelSpec> {
    val group = document.equal.shown ?: return emptyList()
    val equal = document.equal.of(group.name) ?: return emptyList()
    return listOf(
        equalPanel(group) {
            val chosen = document.tools.choice.nets.takeIf { it.size < equal.nets.size }.orEmpty()
            EqualRows(equal, chosen, { document.menuOfNet(it.net) }) { document.chooseNet(it.net) }
            PropertyRows { EqualRuleRow(document, group.name, equal.within, equal.rule.isInTime) }
            ShortestRow(document, equal)
        },
    )
}

internal fun DesignDocument.chooseNet(net: Int) {
    tools.choice.choose(emptySet())
    tools.choice.nets = setOf(net)
}

/** What a right press on the row of [net] offers, which chooses it as in the list of all nets. */
internal fun DesignDocument.menuOfNet(net: Int): List<MenuEntry> {
    if (net !in tools.choice.nets) chooseNet(net)
    return tools.menus.onNets()
}

/** How long each net of a group is, against the least that is allowed. */
@Composable
internal fun EqualRows(equal: EqualNets, chosen: Set<Int>, menu: (EqualNet) -> List<MenuEntry>, onChoose: ((EqualNet) -> Unit)?) {
    val most = (equal.longest?.amount ?: 0.0) / FULL
    fun shareOf(length: Double) = if (most > 0) (length / most).coerceAtLeast(0.0).toFloat() else 0f
    LengthList {
        for (net in equal.nets) {
            ContextMenu({ menu(net) }) {
                val isShort = equal.isShort(net)
                LengthListRow(
                    net.title,
                    equal.lengthOf(net),
                    shares = net.amount?.let { shareOf(it) to shareOf(equal.least ?: 0.0) },
                    isOn = net.net in chosen,
                    isShort = isShort,
                    mark = { LengthMark(net.amount != null && !isShort, if (net.amount == null) "Unrouted" else "Too short") },
                    nameWidth = 84.dp,
                    onPress = onChoose?.let { { it(net) } },
                )
            }
        }
    }
}

/** The rule that the lengths go by, with the way to it. */
@Composable
internal fun EqualRuleRow(document: DesignDocument, group: String, within: Int, isInTime: Boolean) = PropertyRow("Rule") {
    Text(ruleInWords(within, isInTime), Modifier.weight(1f))
    Button("Rules", { document.showEqualRule(group) }, kind = ButtonKind.Text)
}

/** The net that is the furthest from what is allowed, with the tool against that. */
@Composable
private fun ShortestRow(document: DesignDocument, equal: EqualNets) {
    val net = equal.shortest?.takeIf(equal::isShort) ?: return
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, end = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(DittoIcons.Warning, null, size = 16.dp, tint = Ditto.colors.warning)
        Text("${net.title} is ${equal.words(equal.shortageOf(net))} short", Modifier.weight(1f), Ditto.type.small, lines = 2)
        Button("Match lengths", { document.matchEqual(setOf(net.net)) }, kind = ButtonKind.Text)
    }
}

/** Opens the settings of [group] where its lengths are. */
internal fun DesignDocument.showEqualRule(group: String) {
    rules.group = group
    rules.showsLengths = true
    showRules(RulesPage.NET_GROUPS)
}
