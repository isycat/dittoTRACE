package dittotrace.app

import dittotrace.app.FileContent.Entries
import dittotrace.app.FileContent.Items
import dittotrace.app.FileContent.Words
import dittotrace.yaml.YamlError

/**
 * What differs between two versions of the file at [path], named as the app names it; null stands for no such file. Of a file that is
 * only in one of them it is said how much is in there. Nothing is said of files that are not the app's own, or can't be read.
 */
internal fun fileChanges(path: String, before: String?, after: String?): List<ValueChange> {
    if (!path.endsWith(OWN_ENDING) || before == after) return emptyList()
    val (old, new) = try {
        before?.let(FileContent::of) to after?.let(FileContent::of)
    } catch (_: YamlError) {
        return emptyList()
    }
    val rows = ChangeRows()
    for (key in keysOf(old, new)) {
        val (was, now) = old?.entries?.get(key) to new?.entries?.get(key)
        if (old == null || new == null) rows.sum(key, was, now) else rows.compare(null, key, was, now)
    }
    return rows.all
}

private fun keysOf(old: FileContent?, new: FileContent?): Set<String> =
    (old as? Entries)?.entries?.keys.orEmpty() + (new as? Entries)?.entries?.keys.orEmpty()

/** Gathers what differs. An owner is what a value belongs to, such as a part, and is null for the file as a whole. */
private class ChangeRows {
    val all = ArrayList<ValueChange>()

    private fun say(owner: String?, name: String?, before: String?, after: String?) {
        if (before != after) all += ValueChange(listOfNotNull(owner, name).joinToString(": "), before, after)
    }

    /** How much there is under [key]. */
    fun sum(key: String, before: FileContent?, after: FileContent?) {
        if (key in UNSAID) return
        fun of(content: FileContent?) = when {
            content == null -> null
            key == TRACKS -> tracksInWords((content as? Entries)?.entries?.values.orEmpty().sumOf { NetCopper(it).length })
            content is Items -> "${content.items.size}"
            content is Entries -> "${content.entries.values.sumOf { if (it is Items) it.items.size else 1 }}"
            else -> FileWords.value(key, content.first)
        }
        say(null, FileWords.of(key), of(before), of(after))
    }

    fun compare(owner: String?, key: String, before: FileContent?, after: FileContent?) {
        if (before == after || key in UNSAID) return
        val some = after ?: before
        when {
            key == TRACKS -> named(before, after) { net, old, new -> tracks(net.removePrefix("/"), old, new) }
            // Where each of them stands says little beside the values, which go by the same names.
            key == "texts" && owner != null -> changedOf(owner, key, before, after)
            key == "pads" -> named(before, after) { pad, old, new -> say(owner, "Pin $pad", netOf(old), netOf(new)) }
            key == "outline" || key == "holes" -> corners(owner, FileWords.of(key), before.items, after.items)
            before != null && after != null && before::class != after::class -> sum(key, before, after)
            key == "leaves out" -> leftOut(owner, before.texts, after.texts)
            key in FileWords.OPPOSITES && owner != null -> switch(owner, key, before, after)
            some is Items -> list(owner, key, before.items, after.items)
            some is Entries -> entries(owner, key, before, after)
            key in LINES -> line(owner ?: FileWords.of(key), FileWords.of(key), before?.first, after?.first)
            else -> say(
                owner,
                FileWords.of(key),
                before?.let {
                    FileWords.value(key, it.first)
                },
                after?.let { FileWords.value(key, it.first) },
            )
        }
    }

    private fun corners(owner: String?, name: String, before: List<FileContent>, after: List<FileContent>) {
        fun of(corners: List<FileContent>) = if (corners.isEmpty()) null else many(corners.size, "corner")
        if (before.size != after.size) return say(owner, name, of(before), of(after))
        say(owner, name, null, "${before.indices.count { before[it] != after[it] }} of ${of(after)} moved")
    }

    private fun switch(owner: String, key: String, before: FileContent?, after: FileContent?) {
        fun of(side: FileContent?) = side?.let { FileWords.value(key, it.first) } ?: FileWords.ON
        say(owner, FileWords.of(key), of(before), of(after))
    }

    /** What a part is left out of, each as the switch it is. A board names the parts themselves, which are only counted. */
    private fun leftOut(owner: String?, before: Set<String>, after: Set<String>) {
        val differing = (before + after).filter { it in before != it in after }
        fun of(side: Set<String>, one: String) = if (one in side) FileWords.OFF else FileWords.ON
        for (one in differing) FileWords.LEFT_OUT[one]?.let { say(owner, it, of(before, one), of(after, one)) }
        val parts = differing.count { it !in FileWords.LEFT_OUT }
        if (parts > 0) say(owner, FileWords.of("parts"), null, "$parts changed")
    }

    private fun changedOf(owner: String, key: String, before: FileContent?, after: FileContent?) {
        val changed = keysOf(before, after).count { (before as? Entries)?.entries?.get(it) != (after as? Entries)?.entries?.get(it) }
        say(owner, FileWords.of(key), null, "$changed changed")
    }

    private fun named(before: FileContent?, after: FileContent?, compare: (String, FileContent?, FileContent?) -> Unit) {
        for (name in keysOf(before, after)) {
            val (old, new) = (before as? Entries)?.entries?.get(name) to (after as? Entries)?.entries?.get(name)
            if (old != new) compare(name, old, new)
        }
    }

    private fun entries(owner: String?, key: String, before: FileContent?, after: FileContent?) = named(before, after) { name, old, new ->
        val some = new ?: old
        when {
            key == "drawings" -> list(layerWords(name) ?: name, key, old.items, new.items)
            // Here the names are the person's own.
            key !in NAMED -> compare(owner, name, old, new)
            some is Entries -> named(old, new) { inside, was, now ->
                compare(listOfNotNull(owner, name).joinToString(": "), inside, was, now)
            }
            key in LINES && old != null && new != null -> line(listOfNotNull(owner, name).joinToString(": "), null, old.first, new.first)
            key in LINES -> say(owner, name, old?.let { FileWords.one(key) }, new?.let { FileWords.one(key) })
            some is Items -> say(owner, name, old?.let { joined(it) }, new?.let { joined(it) })
            else -> say(owner, name, old?.first, new?.first)
        }
    }

    private fun list(owner: String?, key: String, before: List<FileContent>, after: List<FileContent>) {
        if (key == "nets in classes") return entries(owner, key, byName(before), byName(after))
        if (key in COUNTED) return count(owner, key, before, after)
        val some = before + after
        if (key != "drawings" && some.all { it is Words }) {
            return say(owner, FileWords.of(key), joined(Items(before), key), joined(Items(after), key))
        }
        val pairs = pairs(before, after, IDENTITIES)
        if (pairs.size > MANY) return say(owner, FileWords.of(key), null, "${pairs.size} ${whatHappened(pairs)}")
        for ((old, new) in pairs) item(owner, key, old, new)
    }

    private fun count(owner: String?, key: String, before: List<FileContent>, after: List<FileContent>) {
        if (before.size != after.size) return say(owner, FileWords.of(key), "${before.size}", "${after.size}")
        val changed = pairs(before, after, emptyList()).count { it.second != null }
        if (changed > 0) say(owner, FileWords.of(key), null, "$changed changed")
    }

    private fun item(owner: String?, key: String, before: FileContent?, after: FileContent?) {
        val title = listOfNotNull(owner, titleOf(key, after ?: before)).joinToString(": ")
        if (before == null || after == null) return say(title, null, before?.let { valueOf(key, it) }, after?.let { valueOf(key, it) })
        if (before is Words && after is Words) return line(title, null, before.text, after.text)
        val own = (after as? Entries)?.entries?.keys?.firstOrNull()
        named(before, after) { inside, old, new ->
            when {
                inside != own || old == null -> compare(title, inside, old, new)
                own == "line" -> line(title, null, old.first, new?.first)
                else -> say(title, null, old.first, new?.first)
            }
        }
    }

    /** Compares two lines word for word. What stands before any word goes by [name], or is a place. */
    private fun line(owner: String, name: String?, before: String?, after: String?) {
        val (old, new) = before?.let(FileLine::of) to after?.let(FileLine::of)
        val isSeen = old?.where != new?.where
        say(owner, "Position", if (isSeen) old?.where else old?.whereExactly, if (isSeen) new?.where else new?.whereExactly)
        say(owner.takeIf { it != name }, name ?: "Size", old?.sizesInWords, new?.sizesInWords)
        val words = old?.words?.keys.orEmpty() + new?.words?.keys.orEmpty()
        for (word in words - ALIGNMENTS) {
            val (was, now) = old?.said(word) to new?.said(word)
            // What is only said where it is so is not so where it is missing.
            val isFlag = was == FileWords.YES || now == FileWords.YES
            fun of(side: FileLine?, value: String?) = value ?: FileWords.NO.takeIf { isFlag && side != null }
            say(owner, FileWords.of(word), of(old, was), of(new, now))
        }
        if (words.any { it in ALIGNMENTS }) say(owner, "Alignment", old?.alignment, new?.alignment)
    }

    private fun tracks(net: String, before: FileContent?, after: FileContent?) {
        val (old, new) = before?.let(::NetCopper) to after?.let(::NetCopper)
        val start = all.size
        say(net, "Tracks", old?.lengthInWords, new?.lengthInWords)
        if (old?.lengthInWords != null && new?.lengthInWords != null) {
            say(net, "Track width", old.widths, new.widths)
            say(net, "Layers", old.layers, new.layers)
        }
        say(net, "Vias", old?.viaCount, new?.viaCount)
        if (old?.viaCount != null && new?.viaCount != null) say(net, "Via and drill", old.viaSizes, new.viaSizes)
        // As long and as many as before, so they only go another way.
        if (all.size == start && old != null && new != null) say(net, "Tracks", old.wayBeside(new), new.wayBeside(old))
    }

    private companion object {
        /** More than this in one list is only counted, as nobody reads that many. */
        const val MANY = 100
        const val TRACKS = "tracks"

        /** What only the files need, what is worked out from other values, and what is a name of another file or an id. */
        val UNSAID = setOf(
            "format", "version", "kind", "id", "symbol", "symbol file", "sheet file", "suits", "units", "was", "used references", "members",
            "classes by labels", "never matched", "removed here", "own nets", "kicad settings", "kicad plotting", "auto texts", "items",
            "items on", "bus names in sheets", "old teardrops",
        )

        /** What is said in a line of words and numbers. */
        val LINES = setOf(
            "at", "line", "fill", "net of lines", "evened out", "drawn", "mask", "paste", "vias", "own rules", "net classes", "box",
            "look", "sheet", "track widths", "via sizes", "pair sizes", "teardrops", "drill origin", "grid origin", "border", "lines",
        )

        /** What is told apart by names that the person gave. */
        val NAMED = setOf(
            "fields", "text variables", "net colors", "net classes", "variants", "chains", "bus names", "layer names", "layer uses",
            "nets in classes", "chain classes", "chain net classes", "lines start", "uses", "places",
        )

        /** What has no name, so that only how many there are can be told. */
        val COUNTED =
            setOf("wires", "buses", "junctions", "no connects", "bus entries", "constraints", "generated", "grids", "accepted", "via sizes")

        /** What makes two items the same one, the surest first. */
        val IDENTITIES = listOf<(FileContent) -> Any?>(
            { it.words("id") ?: it.words("symbol") },
            { it.first.takeIf { _ -> it is Entries } },
            { (it as? Entries)?.entries?.keys?.firstOrNull() ?: it.first.substringBefore(' ') },
        )
        val ALIGNMENTS = setOf("left", "right", "up", "down", "top", "bottom")
    }

    private val FileLine.alignment: String
        get() = ALIGNMENTS.filter { it in words }.ifEmpty { listOf("centre") }.joinToString(", ").replaceFirstChar(Char::uppercase)
}

private val FileContent?.items: List<FileContent> get() = (this as? Items)?.items.orEmpty()

private val FileContent?.texts: Set<String>
    get() = when (this) {
        null -> emptySet()
        is Items -> items.mapTo(LinkedHashSet()) { it.first }
        else -> setOf(first)
    }

/** What is said of many things at once, in the words of the git panel. */
private fun whatHappened(pairs: List<Pair<FileContent?, FileContent?>>): String = when {
    pairs.all { it.first == null } -> "added"
    pairs.all { it.second == null } -> "deleted"
    else -> "changed"
}

/** A list of entries of one key each as one, by these keys. */
private fun byName(items: List<FileContent>) = Entries(items.filterIsInstance<Entries>().fold(emptyMap()) { all, one -> all + one.entries })

private fun joined(content: FileContent, key: String = ""): String? = content.items.takeIf { it.isNotEmpty() }?.joinToString(", ") {
    if (key == "keeps out") FileWords.plain(it.first) else layerWords(it.first) ?: it.first
}

private fun netOf(pad: FileContent?): String? = (if (pad is Words) pad.text else pad.words("net"))?.removePrefix("/")

private fun titleOf(key: String, item: FileContent?): String {
    val own = (item as? Entries)?.entries?.keys?.firstOrNull()
    val name = when {
        key == "areas" && item.words("area") == "rules" -> item.words("name") ?: "Keep-out area"
        key == "areas" -> item.words("name") ?: item.words("net")?.removePrefix("/")
        key == "drawings" && own != null && own != "line" -> own
        key == "drawings" -> item?.first?.substringBefore(' ')
        // A power symbol goes by its net, as on the sheet.
        item?.first?.startsWith('#') == true -> (item as? Entries)?.entries?.get("fields").words("Value")
        else -> item?.first?.let { layerWords(it) ?: it }
    }
    return if (key == "drawings") FileWords.of(name.orEmpty()) else name?.ifEmpty { null } ?: FileWords.one(key)
}

/** What is said of an [item] that is only in one of the versions. */
private fun valueOf(key: String, item: FileContent): String {
    val value = (item as? Entries)?.entries?.get("fields").words("Value").takeIf { !item.first.startsWith('#') }
    val drawn = (item as? Words)?.text ?: item.words("line")
    return value?.ifEmpty { null } ?: item.words("text") ?: drawn?.let { FileLine.of(it).where } ?: FileWords.one(key)
}
