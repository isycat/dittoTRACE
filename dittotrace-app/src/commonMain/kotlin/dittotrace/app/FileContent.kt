package dittotrace.app

import dittotrace.yaml.YamlNode

/** What stands in a file of a project, as far as two versions of it have to be told apart. */
internal sealed interface FileContent {
    data class Words(val text: String) : FileContent

    data class Items(val items: List<FileContent>) : FileContent

    data class Entries(val entries: Map<String, FileContent>) : FileContent

    companion object {
        /** Lengths stay the texts they are, so how many places they have doesn't matter. */
        private const val PLACES = 6

        /** Reads all of [text], or stops with a [dittotrace.yaml.YamlError]. */
        fun of(text: String): Entries {
            val entries = LinkedHashMap<String, FileContent>()
            YamlNode.of(text.encodeToByteArray(), PLACES).entries { key, node -> entries[key] = of(node) }
            return Entries(entries)
        }

        private fun of(node: YamlNode): FileContent = when {
            node.isList -> Items(node.list(::of))
            node.hasEntries -> {
                val entries = LinkedHashMap<String, FileContent>()
                // A net can be there twice under the tracks.
                node.entries(mayRepeat = true) { key, inside -> entries[key] = joined(entries[key], of(inside)) }
                Entries(entries)
            }
            else -> Words(node.text())
        }

        private fun joined(first: FileContent?, next: FileContent) =
            if (first is Items && next is Items) Items(first.items + next.items) else next
    }
}

/** The text at [key], or null where there is none. */
internal fun FileContent?.words(key: String): String? = ((this as? FileContent.Entries)?.entries?.get(key) as? FileContent.Words)?.text

/** What comes first in this, which is what an item in a list is. */
internal val FileContent.first: String
    get() = when (this) {
        is FileContent.Words -> text
        is FileContent.Items -> items.firstOrNull()?.first.orEmpty()
        is FileContent.Entries -> entries.values.firstOrNull()?.first.orEmpty()
    }

/**
 * The items of two versions of a list beside each other, where they differ: by the first of [keys] that tells two to be the same thing.
 * A key that is null tells nothing. Those that are only in one of the versions have nothing beside them.
 */
internal fun pairs(
    before: List<FileContent>,
    after: List<FileContent>,
    keys: List<(FileContent) -> Any?>,
): List<Pair<FileContent?, FileContent?>> {
    val old = arrayOfNulls<FileContent>(after.size)
    val (left, open) = before.indices.toMutableSet() to after.indices.toMutableSet()
    for (key in listOf<(FileContent) -> Any?>({ it }) + keys) {
        val waiting = HashMap<Any, ArrayDeque<Int>>()
        for (i in left) key(before[i])?.let { waiting.getOrPut(it, ::ArrayDeque) += i }
        for (i in open.toList()) {
            val at = key(after[i])?.let { waiting[it]?.removeFirstOrNull() } ?: continue
            old[i] = before[at]
            left -= at
            open -= i
        }
    }
    return after.indices.filter { old[it] != after[it] }.map { old[it] to after[it] } + left.map { before[it] to null }
}
