package dittotrace.app

import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import dittotrace.nets.NetClass
import dittotrace.nets.NetClassFinder
import dittotrace.nets.NetClasses
import dittotrace.nets.NetPattern
import dittotrace.project.ProjectBoard

/**
 * Makes net groups of the nets that are [chosen] in a list of them, and takes them apart again. [nets] are the names of all that a group
 * in that list has. Groups are those of [board], or those of the design where it is null. Why something can't be done goes to [refuse].
 */
internal class NetGrouping(
    private val document: DesignDocument,
    private val board: () -> ProjectBoard?,
    private val nets: () -> List<String>,
    private val chosen: () -> Set<String>,
    private val refuse: (String?) -> Unit,
) {
    private val edits: RulesEdits get() = RulesEdits(document, board())

    /** Why no group can be made now, or null where one can. */
    val whyNotGroup: String?
        get() = if (board()?.isLocked == true) IS_LOCKED else "They are a net group already".takeIf { leaving().isOneGroup }

    /** Why the nets can't leave their groups, or null where they can. */
    val whyNotUngroup: String? get() = if (board()?.isLocked == true) IS_LOCKED else leaving().why

    fun group() {
        val why = whyNotGroup
        refuse(why)
        val picked = chosen()
        if (why != null || picked.isEmpty()) return
        edits.run { change("Group ${many(picked.size, "net")}", classes.grouped(picked, nets())) }
    }

    fun ungroup() {
        val leaving = leaving()
        val why = whyNotUngroup
        refuse(why)
        if (why != null) return
        val groups = leaving.whole.map { it.group }
        val name = if (leaving.single.isEmpty() && groups.size == 1) {
            groups.single().name
        } else {
            many(leaving.single.size + leaving.whole.sumOf { it.nets.size }, "net")
        }
        val without = groups.fold(edits.classes) { classes, group -> classes.without(group) }
        edits.change("Ungroup $name", if (leaving.single.isEmpty()) without else without.leftBy(leaving.single, allNets()))
    }

    /** Calls the group [name] what was [typed]. */
    fun rename(name: String, typed: String) {
        val open = document.rules.group
        edits.run { classes.classes[name]?.let { rename(it, typed) } }
        // The rules go on showing the group that they did.
        if (open != name) document.rules.group = open
    }

    /** What a right press on the list offers beside other things. */
    fun menu(groupKeys: String, ungroupKeys: String): List<MenuEntry> {
        val (notGroup, notUngroup) = whyNotGroup to whyNotUngroup
        return listOf(
            MenuItem("Group", SheetIcons.Group, groupKeys, enabled = notGroup == null, why = notGroup.orEmpty()) { group() },
            MenuItem("Ungroup", SheetIcons.Group, ungroupKeys, enabled = notUngroup == null, why = notUngroup.orEmpty()) { ungroup() },
        )
    }

    /** What the chosen nets leave: a group all of whose nets are chosen goes, and others only lose theirs. */
    private fun leaving(): Leaving {
        val classes = edits.classes
        val picked = chosen()
        val touched = NetGroups.of(classes, nets()).filter { of -> !of.group.isDefault && of.nets.any { it in picked } }
        val (whole, parts) = touched.partition { picked.containsAll(it.nets) }
        val (held, single) = parts.flatMap { of -> of.nets.filter { it in picked }.map { it to of.group.name } }
            .partition { (net, group) -> group in classes.labels[net].orEmpty() }
        val why = when {
            touched.isEmpty() -> "Choose nets of a net group first"
            whole.isNotEmpty() || single.isNotEmpty() -> null
            held.size == 1 -> "Its label in the schematic puts it in this group"
            else -> "Their labels in the schematic put them in this group"
        }
        return Leaving(whole, single.toMap(), why, isOneGroup = touched.singleOrNull()?.nets?.toSet() == picked)
    }

    /** The names of the nets of the schematic and of all boards, which share the groups. */
    private fun allNets(): Set<String> {
        val project = document.project
        val names = LinkedHashSet(OpenSchematic.of(project)?.netNames.orEmpty())
        project.head.boards.forEach { board -> project.readBoard(board).nets.table.forEach { _, net -> names += net.name } }
        return names - ""
    }

    private class Leaving(val whole: List<NetGroup>, val single: Map<String, String>, val why: String?, val isOneGroup: Boolean)
}

/**
 * This with a new group of just [nets], which each belong to it more than to any other group. Others no longer name them. [all] are the
 * nets that there are.
 */
internal fun NetClasses.grouped(nets: Set<String>, all: Collection<String>): NetClasses {
    val left = copy(patterns = patterns.filter { pattern -> nets.none(pattern::isJust) })
    val finder = NetClassFinder(left)
    val rivals = nets.mapTo(HashSet()) { finder[it].classes.first().name }
    val name = freeName()
    val own = left.classes.values.sortedWith(NetGroups.order)
    val at = own.indexOfFirst { it.name in rivals }
    val classes = if (at < 0) {
        own + NetClass(name, priority = (own.maxOfOrNull { it.priority } ?: -1) + 1)
    } else {
        (own.take(at) + NetClass(name) + own.drop(at)).mapIndexed { index, group -> group.copy(priority = index) }
    }
    return left.copy(
        classes = classes.associateBy {
            it.name
        },
        patterns = left.patterns + nets.map { NetPattern(justNamed(it, all), name) },
    )
}

/** This without the nets that leave a group, each with the name of that. A pattern that such a net is like becomes the names of the rest of [all]. */
internal fun NetClasses.leftBy(nets: Map<String, String>, all: Collection<String>): NetClasses = copy(
    patterns = patterns.flatMap { pattern ->
        val out = nets.filterValues { it == pattern.className }.keys
        if (out.none(pattern::matches)) {
            listOf(pattern)
        } else {
            all.filter { it !in out && pattern.matches(it) }.map { NetPattern(justNamed(it, all), pattern.className) }
        }
    }.distinct(),
)

/** Whether this is there for the net called [name] alone. */
private fun NetPattern.isJust(name: String): Boolean = pattern == withoutMeaning(name) || (pattern == name && name.none { it in WILDCARDS })

/** The pattern that only the net called [name] is like, of [all]. It is the name itself wherever that will do. */
private fun justNamed(name: String, all: Collection<String>): String {
    val plain = NetPattern(name, "")
    val isEnough = name.none { it in WILDCARDS } && all.none { it != name && plain.matches(it) }
    return if (isEnough) name else withoutMeaning(name)
}

/** The regular expression for just [name]. */
private fun withoutMeaning(name: String): String = buildString {
    for (letter in name) {
        if (letter in MEANT) append('\\')
        append(letter)
    }
}

/** What the keys for it do. */
internal const val GROUPS = "Makes a net group of the chosen nets"
internal const val UNGROUPS = "Takes the chosen nets out of their group, or a whole group apart"

private const val WILDCARDS = "*?"

/** What means something in a regular expression. */
private const val MEANT = ".*+?^\${}()|[]\\"
