package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Chip
import com.isycat.compose.ditto.ColourField
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Paint
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.SettingsAside
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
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
internal class NetGroup(val group: NetClass, val sizes: NetClass, val nets: List<String>) {
    val title: String get() = if (group.isDefault) "All other nets" else group.name
}

internal object NetGroups {
    fun of(classes: NetClasses, nets: List<String>): List<NetGroup> {
        val finder = NetClassFinder(classes)
        val names = nets.filter { it.isNotEmpty() }
        val own = classes.classes.values.sortedWith(compareBy({ it.priority }, { it.name }))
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
    change("Rename ${group.name}", classes.with(group.copy(name = name), group.name))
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
        Modifier.renameKey(design.rules.group.let { it != null && it != edits.classes.default.name }) { renaming = design.rules.group },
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

private val NetClass.ink: Color
    get() = boardColor.takeIf { it.alpha > 0 }?.let { Color(it.red.toFloat(), it.green.toFloat(), it.blue.toFloat()) } ?: NO_INK

@Composable
private fun GroupSettings(design: DesignDocument, edits: RulesEdits, of: NetGroup) {
    val group = of.group
    val sizes = of.sizes
    fun set(changed: NetClass) = edits.change("Change ${of.title}", edits.classes.with(changed, group.name))
    PropertyRows {
        if (!group.isDefault) {
            PropertyRow("Name") {
                Field(group.name, { edits.rename(group, it) }, "Name", Modifier.weight(1f))
            }
        }
        PropertyRow("Colour") {
            ColourField(Paint.Solid(group.ink), {
                set(group.copy(boardColor = KernelColor(it.red.toDouble(), it.green.toDouble(), it.blue.toDouble())))
            }, "Colour", Modifier.weight(1f))
        }
        PropertyRow("Track") { RuleLength("Track", sizes.trackWidth, null) { set(group.copy(trackWidth = it)) } }
        PropertyRow("Clearance") { RuleLength("Clearance", sizes.clearance, null, least = 0) { set(group.copy(clearance = it)) } }
        PropertyRow("Via") {
            RuleLength("Via", sizes.viaDiameter, null) { set(group.copy(viaDiameter = it)) }
            RuleLength("Drill of a via", sizes.viaDrill, null) { set(group.copy(viaDrill = it)) }
        }
        PropertyRow("Laser via") {
            RuleLength("Laser via", sizes.microviaDiameter, null) { set(group.copy(microviaDiameter = it)) }
            RuleLength("Drill of a laser via", sizes.microviaDrill, null) { set(group.copy(microviaDrill = it)) }
        }
        PropertyRow("Buried via") {
            RuleLength("Buried via", sizes.buriedViaDiameter ?: sizes.viaDiameter, null) { set(group.copy(buriedViaDiameter = it)) }
            RuleLength("Drill of a buried via", sizes.buriedViaDrill ?: sizes.viaDrill, null) { set(group.copy(buriedViaDrill = it)) }
        }
        SwitchRow("Narrow at small pads", sizes.narrowsAtPads ?: design.wishes[Wishes.Wish.NARROW], {
            set(group.copy(narrowsAtPads = it))
        })
    }
    Section("Pair") {
        PropertyRow("Track") { RuleLength("Track of a pair", sizes.pairWidth, null) { set(group.copy(pairWidth = it)) } }
        PropertyRow("Gap") { RuleLength("Gap of a pair", sizes.pairGap, null) { set(group.copy(pairGap = it)) } }
    }
    if (group.isDefault) return
    Section("Nets") { GroupNets(edits, of) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupNets(edits: RulesEdits, of: NetGroup) {
    val group = of.group
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        of.nets.take(MOST_CHIPS).forEach { Chip(it.removePrefix("/"), on = false, onChange = {}) }
    }
    PropertyRows {
        PropertyRow("Names like") {
            val patterns = edits.classes.patterns.filter { it.className == group.name }.joinToString { it.pattern }
            Field(patterns, { typed ->
                val new = typed.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { NetPattern(it, group.name) }
                edits.change(
                    "Change ${of.title}",
                    edits.classes.run {
                        copy(
                            patterns =
                            this.patterns.filter { it.className != group.name } + new,
                        )
                    },
                )
            }, "Names like", Modifier.weight(1f))
        }
    }
}

private val NO_INK = Color(0xFF7E7C96)
private val NETS_WIDE = 130.dp
private val TRACK_WIDE = 70.dp
private val VIA_WIDE = 110.dp
private const val MOST_CHIPS = 60
