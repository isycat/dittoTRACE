package dittotrace.app

import dittotrace.model.Uuid
import dittotrace.model.UuidPath
import dittotrace.model.compareNatural
import dittotrace.schematic.Group
import dittotrace.schematic.SheetFile

/** Names a group that someone made of things on the [sheet] at that path, by its handle there. */
internal data class GroupKey(val sheet: UuidPath, val item: Int)

/** A group as the list of sheets shows it, with the [parts] and [groups] right in it. */
internal class SheetGroup(val key: GroupKey, name: String, val parts: List<SheetPart>, val groups: List<SheetGroup>) {
    val title: String = name.ifEmpty { "Group" }

    /** The parts in it and in the groups within it. */
    val all: List<SheetPart> = parts + groups.flatMap { it.all }
}

/** The groups in this file with any of the [parts] of the sheet at [path], but for those within others, in the order that a person would sort them. */
internal fun SheetFile.groupsOf(path: UuidPath, parts: List<SheetPart>): List<SheetGroup> {
    val groups = LinkedHashMap<Uuid, Pair<Int, Group>>()
    items.forEach { handle, item -> if (item is Group) groups[item.id] = handle to item }
    if (groups.isEmpty()) return emptyList()
    val partOf = parts.associateBy { items[it.key.item].id }
    // Each thing is in one group. A file can say otherwise, and even have groups go round in a ring.
    val seen = HashSet<Uuid>()

    fun read(handle: Int, group: Group): SheetGroup {
        val members = group.members.filter(seen::add)
        val inside = members.mapNotNull(groups::get).map { (at, within) -> read(at, within) }
        val own = members.mapNotNull(partOf::get).sortedWith { a, b -> compareNatural(a.reference, b.reference) }
        return SheetGroup(GroupKey(path, handle), group.name, own, inside.inOrder())
    }

    val within = groups.values.flatMapTo(HashSet()) { it.second.members }
    return groups.values.filter {
        it.second.id !in within && seen.add(it.second.id)
    }.map { (handle, group) -> read(handle, group) }.inOrder()
}

private fun List<SheetGroup>.inOrder() = filter { it.all.isNotEmpty() }.sortedWith { a, b -> compareNatural(a.title, b.title) }

/** The group at [handle] with all that is in it and in the groups within it, by their handles. */
internal fun SheetFile.wholeGroup(handle: Int): Set<Int> {
    val handles = HashMap<Uuid, Int>()
    items.forEach { at, item -> handles[item.id] = at }
    val found = LinkedHashSet<Int>()
    val left = arrayListOf(handle)
    while (left.isNotEmpty()) {
        val next = left.removeLast()
        if (found.add(next)) (items.find(next) as? Group)?.members?.mapNotNullTo(left, handles::get)
    }
    return found
}

/** What the keys for it do, on the schematic as on a board. */
internal const val GROUPS = "Makes a net group of the selected nets, or a group of the selected parts and drawings"
internal const val UNGROUPS = "Takes the selected nets out of their group, or a whole group apart"
internal const val TWO_FIRST = "Select two or more things first"
internal const val GROUP_ALREADY = "They are a group already"
internal const val GROUP_FIRST = "Select a group first"
