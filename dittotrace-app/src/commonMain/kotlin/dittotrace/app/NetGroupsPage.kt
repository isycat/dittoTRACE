package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ColourField
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.LocalLabelColumn
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Paint
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.SettingsAside
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.TagField
import com.isycat.compose.ditto.Text
import dittotrace.board.lengths.EqualNets
import dittotrace.nets.NetClass
import dittotrace.nets.NetClassFinder
import dittotrace.nets.NetClasses
import dittotrace.nets.NetPattern
import dittotrace.painting.FlatEye
import dittotrace.drawing.Color as KernelColor

/** The groups that nets are in, with the sizes of their tracks and vias. */
@Composable
internal fun netGroupsPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.NET_GROUPS
    val edits = remember(design.project, design.board) { RulesEdits(design) }
    val groups =
        remember(edits) {
            NetGroups.of(
                edits.classes,
                edits.board?.nets?.table?.let { nets ->
                    buildList { nets.forEach { _, net -> add(net.name) } }
                }.orEmpty(),
            )
        }
    val chosen = design.rules.group?.let { name -> groups.find { it.group.name == name } }
    val section = SettingsSection(
        "Net groups",
        action = {
            Button("Add a group", {
                val name = edits.classes.freeName()
                edits.change("Add $name", edits.classes.with(NetClass(name, priority = edits.classes.classes.size)))
                design.rules.group = name
            }, icon = DittoIcons.Add)
        },
    ) { GroupList(design, edits, groups) }
    return SettingsPage(
        page.name,
        page.title,
        page.icon(),
        listOf(section),
        aside = chosen?.let { of -> SettingsAside(of.title, { design.rules.group = null }) { GroupSettings(design, edits, of) } },
    )
}

/** A [group] with the [nets] that are in it and the sizes that hold for them. */
internal class NetGroup(
    val group: NetClass,
    val sizes: NetClass,
    val nets: List<String>,
    /** How long its nets are, where they are to be equally long and that is shown. */
    val equal: EqualNets? = null,
) {
    val title: String get() = if (group.isDefault) "All other nets" else group.name
}

internal object NetGroups {
    /** Of the groups that a net is in, the first of these is the one that it goes by. */
    val order: Comparator<NetClass> = compareBy({ it.priority }, { it.name })

    fun of(classes: NetClasses, nets: List<String>): List<NetGroup> {
        val finder = NetClassFinder(classes)
        val names = nets.filter { it.isNotEmpty() }
        val own = classes.classes.values.sortedWith(order)
        return (listOf(classes.default) + own).map { group ->
            NetGroup(group, group.orElse(classes.default), names.filter { net -> finder[net].classes.first().name == group.name })
        }
    }
}

internal fun NetClasses.freeName(): String = generateSequence(1) { it + 1 }.map {
    if (it ==
        1
    ) {
        "Group"
    } else {
        "Group $it"
    }
}.first { it !in classes }

/** This with [group] in the place of the one called [old]. */
internal fun NetClasses.with(group: NetClass, old: String = group.name): NetClasses = if (group.isDefault) {
    copy(default = group)
} else {
    fun name(it: String) = if (it == old) group.name else it
    copy(
        classes = classes - old + (group.name to group),
        patterns = patterns.map { it.copy(className = name(it.className)) },
        labels = labels.mapValues { (_, names) -> names.mapTo(LinkedHashSet(), ::name) },
    )
}

/** Calls [group] what was [typed], unless another group has that name. */
internal fun RulesEdits.rename(group: NetClass, typed: String) {
    val name = typed.trim()
    if (name.isEmpty() || name == NetClass.DEFAULT_NAME || name in classes.classes) return
    change("Rename ${group.name}", classes.with(group.copy(name = name), group.name)) { it.withLabelsRenamed(group.name, name) }
    design.rules.group = name
}

internal fun NetClasses.without(group: NetClass): NetClasses =
    copy(classes = classes - group.name, patterns = patterns.filter { it.className != group.name })

@Composable
private fun ColumnScope.GroupList(design: DesignDocument, edits: RulesEdits, groups: List<NetGroup>) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, end = 6.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp)) {
        val quiet = Ditto.colors.onSurfaceVariant
        Text("Group", Modifier.weight(1f), color = quiet)
        Text("Nets", Modifier.width(NETS_WIDE), color = quiet)
        Text("Track", Modifier.width(TRACK_WIDE), color = quiet, align = TextAlign.End)
        Text("Via and drill", Modifier.width(VIA_WIDE), color = quiet, align = TextAlign.End)
    }
    var renaming by remember { mutableStateOf<String?>(null) }
    ItemList(
        groups.map { of ->
            ListItem(of.group.name, of.title, icon = TraceIcons.Swatch, color = of.group.ink, trail = { Sizes(of) })
        },
        design.rules.group,
        { design.rules.group = it },
        menu = { name ->
            val group = groups.first { it.group.name == name }.group
            if (group.isDefault) {
                emptyList()
            } else {
                listOf(
                    MenuItem("Rename", DittoIcons.Edit, keys = "F2") { renaming = name },
                    MenuItem("Remove", DittoIcons.Delete, deletes = true) {
                        edits.change("Remove $name", edits.classes.without(group))
                    },
                )
            }
        },
        naming = renaming,
        onName = { name, new ->
            renaming = null
            edits.classes.classes[name]?.let { edits.rename(it, new.orEmpty()) }
        },
    )
}

@Composable
private fun Sizes(of: NetGroup) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    val quiet = Ditto.colors.onSurfaceVariant
    val pair = if (of.group.pairWidth != null && of.nets.size == 2 && !of.group.isDefault) ", a pair" else ""
    Text("${of.nets.size}$pair", Modifier.width(NETS_WIDE), color = quiet)
    Text("${inMillimetres(of.sizes.trackWidth)} mm", Modifier.width(TRACK_WIDE), color = quiet, align = TextAlign.End)
    Text(
        "${inMillimetres(of.sizes.viaDiameter)} / ${inMillimetres(of.sizes.viaDrill)} mm",
        Modifier.width(VIA_WIDE),
        color = quiet,
        align = TextAlign.End,
    )
}

private fun inMillimetres(length: Int?): String = length?.let { "${it / FlatEye.BOARD_UNITS}".removeSuffix(".0") } ?: "–"

internal val NetClass.ink: Color
    get() = boardColor.takeIf { it.alpha > 0 }?.let { Color(it.red.toFloat(), it.green.toFloat(), it.blue.toFloat()) } ?: NO_INK

@Composable
private fun GroupSettings(design: DesignDocument, edits: RulesEdits, of: NetGroup) {
    val group = of.group
    val sizes = of.sizes
    fun set(changed: NetClass) = edits.change("Change ${of.title}", edits.classes.with(changed, group.name))
    PropertyRows {
        PropertyRow("Colour") {
            ColourField(Paint.Solid(group.ink), {
                set(group.copy(boardColor = KernelColor(it.red.toDouble(), it.green.toDouble(), it.blue.toDouble())))
            }, "Colour", Modifier.weight(1f))
        }
        PropertyRow("Clearance") { RuleLength("Clearance", sizes.clearance, null, range = FROM_ZERO) { set(group.copy(clearance = it)) } }
    }
    Section("Tracks") {
        PropertyRows {
            ColumnNames("Width", "Gap")
            TwoLengths("Track", { RuleLength("Track Width", sizes.trackWidth, null) { set(group.copy(trackWidth = it)) } })
            TwoLengths(
                "Pair",
                { RuleLength("Pair Width", sizes.pairWidth, null) { set(group.copy(pairWidth = it)) } },
                { RuleLength("Pair Gap", sizes.pairGap, null) { set(group.copy(pairGap = it)) } },
            )
            SwitchRow("Narrow at small pads", sizes.narrowsAtPads ?: design.wishes[Wishes.Wish.NARROW], {
                set(group.copy(narrowsAtPads = it))
            })
        }
    }
    Section("Vias") { GroupVias(of, ::set) }
    if (group.isDefault) return
    GroupLengths(design.rules, of) { set(group.copy(equalLengths = it)) }
    Section("Nets") { GroupNets(edits, of) }
}

@Composable
private fun GroupVias(of: NetGroup, set: (NetClass) -> Unit) = PropertyRows {
    val group = of.group
    val sizes = of.sizes
    ColumnNames("Size", "Drill")
    TwoLengths(
        "Via",
        { RuleLength("Via Size", sizes.viaDiameter, null) { set(group.copy(viaDiameter = it)) } },
        { RuleLength("Via Drill", sizes.viaDrill, null) { set(group.copy(viaDrill = it)) } },
    )
    TwoLengths(
        "Laser via",
        { RuleLength("Laser via Size", sizes.microviaDiameter, null) { set(group.copy(microviaDiameter = it)) } },
        { RuleLength("Laser via Drill", sizes.microviaDrill, null) { set(group.copy(microviaDrill = it)) } },
    )
    TwoLengths(
        "Buried via",
        { RuleLength("Buried via Size", sizes.buriedViaDiameter ?: sizes.viaDiameter, null) { set(group.copy(buriedViaDiameter = it)) } },
        { RuleLength("Buried via Drill", sizes.buriedViaDrill ?: sizes.viaDrill, null) { set(group.copy(buriedViaDrill = it)) } },
    )
}

/** Names the two columns of the rows below, over the text of their fields. */
@Composable
private fun ColumnNames(first: String, second: String) =
    Row(Modifier.fillMaxWidth().height(NAMES_HIGH), verticalAlignment = Alignment.CenterVertically) {
        if (!Ditto.touch) Spacer(Modifier.width(LocalLabelColumn.current?.width ?: Ditto.sizes.label))
        Row(Modifier.weight(1f), Arrangement.spacedBy(BETWEEN_FIELDS)) {
            val style = Ditto.type.caption.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
            listOf(first, second).forEach {
                Text(it, Modifier.weight(1f).padding(start = Ditto.sizes.fieldPadding), style, Ditto.colors.onSurfaceVariant)
            }
        }
    }

/** A row of two fields that are equally wide. Where there is no [second], its place stays empty. */
@Composable
private fun TwoLengths(
    name: String,
    first: @Composable RowScope.() -> Unit,
    second: @Composable RowScope.() -> Unit = { Spacer(Modifier.weight(1f)) },
) = PropertyRow(name) {
    Row(Modifier.weight(1f), Arrangement.spacedBy(BETWEEN_FIELDS)) {
        first()
        second()
    }
}

@Composable
private fun GroupNets(edits: RulesEdits, of: NetGroup) = PropertyRows {
    val group = of.group
    PropertyRow("Names like", wraps = true) {
        TagField(edits.classes.patterns.filter { it.className == group.name }.map { it.pattern }, { patterns ->
            val others = edits.classes.patterns.filter { it.className != group.name }
            edits.change("Change ${of.title}", edits.classes.copy(patterns = others + patterns.map { NetPattern(it, group.name) }))
        }, "Names like", Modifier.weight(1f), placeholder = "Add a pattern")
    }
    if (of.nets.isNotEmpty()) {
        PropertyRow("Contains", wraps = true) {
            Text(
                of.nets.take(MOST_NAMES).joinToString {
                    it.removePrefix("/")
                },
                Modifier.weight(1f).padding(vertical = BESIDE_NAME),
                lines = Int.MAX_VALUE,
            )
        }
    }
}

private val NO_INK = Color(0xFF7E7C96)
private val NETS_WIDE = 130.dp
private val TRACK_WIDE = 70.dp
private val VIA_WIDE = 110.dp
private val NAMES_HIGH = 16.dp
private val BETWEEN_FIELDS = 4.dp

/** Brings the first line of a text level with the name of its row. */
private val BESIDE_NAME = 7.dp
private const val MOST_NAMES = 60
