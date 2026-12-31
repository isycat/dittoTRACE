package dittotrace.app

import dittotrace.board.rules.RuleFile
import dittotrace.model.LayerSet

/** A rule of the person's own as its [text] says it. One that [isOn] not is kept as a comment, so that no program follows it. */
internal data class OwnRule(val text: String, val isOn: Boolean = true) {
    val name: String get() = NAME.find(text)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }.orEmpty()

    fun named(name: String): OwnRule = copy(text = NAME.replaceFirst(text, Regex.escapeReplacement("(rule \"${name.replace("\"", "'")}\"")))

    /** What is wrong with it, or null. */
    fun fault(layersNamed: (String) -> LayerSet): String? {
        if (closing(text, 0) != text.length) return "It has to be one rule in parentheses"
        val read = RuleFile.read("$VERSION\n$text", layersNamed)
        return read.faults.firstOrNull()?.message ?: if (read.rules.size == 1) null else "It has to be one rule in parentheses"
    }

    private companion object {
        val NAME = Regex("""\(\s*rule\s+(?:"([^"]*)"|([^\s()"]+))""")
    }
}

/** The rules a person wrote for a board, in the order in which they count, and [others]: what else stands in their file. */
internal class OwnRules private constructor(private val before: String, val rules: List<OwnRule>) {
    fun with(rules: List<OwnRule>) = OwnRules(before, rules)

    /** As a rule file has them, or null where there is nothing in it. */
    fun text(): String? = if (rules.isEmpty() && before.isEmpty()) {
        null
    } else {
        (
            listOf(VERSION, before).filter {
                it.isNotEmpty()
            } + rules.map { if (it.isOn) it.text else it.text.prependIndent("# ") }
            ).joinToString("\n\n", postfix = "\n")
    }

    companion object {
        /** Reads the rules of a file. */
        fun read(text: String?): OwnRules = OwnRulesReader(text.orEmpty().replace("\r\n", "\n")).run { OwnRules(before(), rules) }
    }

    /** Takes a rule file apart into the texts of its rules. */
    private class OwnRulesReader(private val text: String) {
        val rules = ArrayList<OwnRule>()
        private val comments = ArrayList<String>()

        init {
            var at = 0
            while (at < text.length) {
                at = when (text[at]) {
                    '(' -> list(at)
                    '#' -> comment(at)
                    else -> at + 1
                }
            }
        }

        /** The comments that are no rules which are switched off. */
        fun before() = comments.joinToString("\n") { "# $it" }

        private fun list(start: Int): Int {
            val end = closing(text, start)
            val kept = ArrayList<String>()
            val off = ArrayList<String>()
            // The app's own files put what stood before a rule into it.
            text.substring(start, end).lines().forEach { if (it.trimStart().startsWith('#')) off += it.commented() else kept += it }
            val rule = kept.joinToString("\n")
            if (off.isNotEmpty()) addComment(off)
            if (RULE.matchesAt(rule, 0)) rules += OwnRule(rule)
            return end
        }

        private fun comment(start: Int): Int {
            val lines = ArrayList<String>()
            var at = start
            while (at < text.length) {
                val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
                val line = text.substring(at, end)
                if (!line.trimStart().startsWith('#')) break
                lines += line.commented()
                at = minOf(end + 1, text.length)
            }
            addComment(lines)
            return at
        }

        /** Sorts the [lines] of comments into rules that are switched off and words. */
        private fun addComment(lines: List<String>) {
            var at = 0
            while (at < lines.size) {
                val rest = lines.drop(at).joinToString("\n")
                val end = if (RULE.matchesAt(rest, 0)) closing(rest, 0) else 0
                if (end > 0 && rest[end - 1] == ')') {
                    rules += OwnRule(rest.substring(0, end), isOn = false)
                    at += rest.substring(0, end).count { it == '\n' } + 1
                } else {
                    if (lines[at].isNotBlank()) comments += lines[at]
                    at++
                }
            }
        }

        private fun String.commented() = trimStart().drop(1).removePrefix(" ")
    }
}

private const val VERSION = "(version 1)"
private val RULE = Regex("""\(\s*rule[\s"]""")

/** Where the list that opens at [start] of [text] ends, or the end of the text where it never does. */
private fun closing(text: String, start: Int): Int {
    var depth = 0
    var isQuoted = false
    var at = start
    while (at < text.length) {
        when {
            text[at] == '"' -> isQuoted = !isQuoted
            isQuoted -> Unit
            text[at] == '(' -> depth++
            text[at] == ')' -> if (--depth == 0) return at + 1
        }
        at++
    }
    return text.length
}
