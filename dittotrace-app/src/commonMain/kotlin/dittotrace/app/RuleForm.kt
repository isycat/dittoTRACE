package dittotrace.app

import dittotrace.board.rules.Constraint
import dittotrace.board.rules.ConstraintKind
import dittotrace.board.rules.Limits
import dittotrace.board.rules.RuleFile
import dittotrace.model.LayerSet
import dittotrace.model.Severity

/** What a rule can be for, where fields say it. */
internal enum class RuleSubject(val title: String, val kind: ConstraintKind, val hasMost: Boolean = true) {
    PAIR_GAP("Gap in a pair", ConstraintKind.PAIR_GAP),
    GAP("Gap to other copper", ConstraintKind.CLEARANCE, hasMost = false),
    WIDTH("Track width", ConstraintKind.TRACK_WIDTH),
    LENGTH("Length", ConstraintKind.LENGTH),
    VIAS("Number of vias", ConstraintKind.VIA_COUNT),
    HOLE("Hole size", ConstraintKind.HOLE_SIZE),
    EDGE("Gap to the edge", ConstraintKind.EDGE_CLEARANCE, hasMost = false),
    NO_TRACKS("No tracks near a part", ConstraintKind.PHYSICAL_CLEARANCE, hasMost = false),
    ;

    val isCount: Boolean get() = this == VIAS
}

/** What a rule holds for. */
internal enum class RuleScope(val title: String) {
    ALL("Everything"),
    GROUP("Nets in a group"),
    NET("One net"),
}

/** A rule as its fields say it. [least] and [most] are in the units of the board, or a number of vias. */
internal data class RuleForm(
    val name: String,
    val subject: RuleSubject = RuleSubject.GAP,
    val least: Int? = null,
    val most: Int? = null,
    val scope: RuleScope = RuleScope.ALL,
    /** The group, the net or the part that it is about. */
    val target: String = "",
    /** The layer as the file has it, or nothing for any. */
    val layer: String = "",
    val isError: Boolean = true,
) {
    val rule: OwnRule
        get() {
            val lines = listOfNotNull(
                "(constraint ${subject.kind.word}${least.limit("min")}${most.takeIf { subject.hasMost }.limit("max")})",
                if (layer.isEmpty()) null else "(layer \"$layer\")",
                if (isError) null else "(severity warning)",
                condition.takeIf { it.isNotEmpty() }?.let { "(condition \"$it\")" },
            )
            return OwnRule(lines.joinToString("", "(rule \"${name.replace("\"", "'")}\"", ")") { "\n  $it" })
        }

    private fun Int?.limit(word: String) = if (this ==
        null
    ) {
        ""
    } else {
        " ($word ${if (subject.isCount) "$this" else plainMillimetres(this) + "mm"})"
    }

    private val condition: String
        get() = when {
            subject == RuleSubject.NO_TRACKS -> "$TRACKS_NEAR$target$END"
            scope == RuleScope.GROUP -> "$IN_GROUP$target$END"
            scope == RuleScope.NET -> "$OF_NET$target'"
            else -> ""
        }

    /** What it asks for, in one line. */
    val words: String
        get() {
            val unit = if (subject.isCount) "" else " mm"
            val (from, to) = listOf(
                least,
                most.takeIf {
                    subject.hasMost
                },
            ).map { each -> each?.let { if (subject.isCount) "$it" else plainMillimetres(it) } }
            if (subject == RuleSubject.NO_TRACKS) return "No tracks within ${from ?: 0} mm of $target"
            val range = when {
                from != null && to != null -> "between $from and $to$unit"
                to != null -> "at most $to$unit"
                else -> "at least ${from ?: 0}$unit"
            }
            val lead = if (subject == RuleSubject.PAIR_GAP) "Gap $range" else range.replaceFirstChar { it.uppercase() }
            return lead + when (scope) {
                RuleScope.ALL -> ""
                RuleScope.GROUP -> ", nets in $target"
                RuleScope.NET -> ", net ${target.removePrefix("/")}"
            }
        }

    companion object {
        private const val IN_GROUP = "A.hasNetclass('"
        private const val OF_NET = "A.NetName == '"
        private const val TRACKS_NEAR = "A.Type == 'Track' && B.memberOfFootprint('"
        private const val END = "')"

        /** The fields that say what [rule] says, or null where it says more than they can. */
        fun of(rule: OwnRule, layersNamed: (String) -> LayerSet): RuleForm? {
            val file = RuleFile.read("(version 1)\n${rule.text}", layersNamed)
            val read = file.rules.singleOrNull()?.takeIf { file.faults.isEmpty() && it.severity in LEVELS }
            val limit = read?.constraints?.singleOrNull()
            val subject = RuleSubject.entries.find { it.kind == limit?.kind && it.says(limit) } ?: return null
            return read?.let {
                RuleForm(
                    rule.name,
                    subject,
                    limit?.limits?.least,
                    limit?.limits?.most,
                    layer = it.layerText,
                    isError = it.severity != Severity.WARNING,
                ).about(it.condition?.text.orEmpty())
            }
        }

        /** Whether the range of this has room for all that [limit] says. */
        private fun RuleSubject.says(limit: Constraint): Boolean {
            val limits = limit.limits
            return limit == Constraint(kind, Limits(limits.least, null, limits.most)) && (hasMost || limits.most == null)
        }

        private val LEVELS = listOf(null, Severity.ERROR, Severity.WARNING)

        private fun RuleForm.about(condition: String): RuleForm? {
            fun target(start: String, end: String) =
                condition.takeIf { it.startsWith(start) && it.endsWith(end) }?.removeSurrounding(start, end)?.takeIf { '\'' !in it }
            return when {
                subject == RuleSubject.NO_TRACKS -> target(TRACKS_NEAR, END)?.let { copy(target = it) }
                condition.isBlank() -> this
                else -> target(IN_GROUP, END)?.let { copy(scope = RuleScope.GROUP, target = it) }
                    ?: target(OF_NET, "'")?.let { copy(scope = RuleScope.NET, target = it) }
            }
        }
    }
}

/** A [size] of the board in millimetres with all its digits and no more, as `0.15`. */
private fun plainMillimetres(size: Int): String {
    val digits = (size % UNITS).toString().padStart(DIGITS, '0').trimEnd('0')
    return "${size / UNITS}" + if (digits.isEmpty()) "" else ".$digits"
}

private const val UNITS = 1_000_000
private const val DIGITS = 6
