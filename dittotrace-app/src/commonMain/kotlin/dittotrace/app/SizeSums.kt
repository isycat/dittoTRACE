package dittotrace.app

import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.Sums
import com.isycat.compose.ditto.Worked
import dittotrace.board.Constraint
import dittotrace.painting.FlatEye
import kotlin.math.abs

/** What was typed for something drawn, by the place of its field: [values] in nanometres or degrees, and the [sums] that some are of. */
internal class Typed(private val values: Map<Int, Double> = emptyMap(), private val sums: Map<Int, String> = emptyMap()) {
    val isEmpty: Boolean get() = values.isEmpty()

    val size: Int get() = values.size

    operator fun get(index: Int): Double? = values[index]

    operator fun contains(index: Int): Boolean = index in values

    fun sum(index: Int): String? = sums[index]

    fun with(index: Int, value: Double, sum: String?): Typed = Typed(
        values + (index to value),
        if (sum ==
            null
        ) {
            sums - index
        } else {
            sums + (index to sum)
        },
    )

    /** All of this and of [other]. */
    fun and(other: Typed): Typed = Typed(values + other.values, sums + other.sums)

    /** Only what was typed at [index], as if it had been at [new]. */
    fun only(index: Int, new: Int = index): Typed = values[index]?.let { Typed().with(new, it, sums[index]) } ?: Typed()
}

/** This size, with the [sum] that was typed for it, or with none. */
internal fun Constraint.withSum(sum: String?): Constraint =
    copy(properties = if (sum == null) properties - SUM else properties + (SUM to sum))

/** The sum that was typed for this size, as long as it still comes to what the size is. */
internal val Constraint.sum: String?
    get() {
        val sum = properties[SUM] ?: return null
        val isAngle = kind == Constraint.Kind.ANGULAR_DIMENSION
        val worked = Sums().work(sum, if (isAngle) Measure.Degrees else Measure.Millimetres) as? Worked.Value ?: return null
        val now = (value ?: return null) / if (isAngle) 1.0 else FlatEye.BOARD_UNITS
        return sum.takeIf { abs(worked.value - now) <= SAME_VALUE }
    }

/**
 * [text], typed where a size in [unit] is asked for, as that size keeps it: numbers without a unit get this one, as in dittoCAD, so that
 * 20+4 is kept as 20 mm + 4 mm and 10*2 as 10 mm * 2. Null for a number by itself in that unit, of which nothing is to be kept.
 */
internal fun keptSum(text: String, unit: Measure): String? {
    val typed = text.trim()
    val term = TermReader(typed).whole() ?: return typed.takeIf { it.isNotEmpty() }
    val number = (if (term is Term.Minus) term.of else term) as? Term.Number
    if (number != null && (number.unit.isEmpty() || unit.named(number.unit))) return null
    val written = term.takenIn(unit.symbol) ?: term.withUnits(unit.symbol)
    return if (written == term) typed else written.words()
}

/** A sum as it was typed. */
private sealed interface Term {
    data class Number(val digits: String, val unit: String) : Term

    data class Minus(val of: Term) : Term

    data class Two(val sign: Char, val left: Term, val right: Term) : Term {
        val isSum: Boolean get() = sign == '+' || sign == '-'
    }
}

/** This with [unit] for the numbers of a sum or product that has none at all, or null where it has one. */
private fun Term.takenIn(unit: String): Term? = when (this) {
    is Term.Number -> if (this.unit.isEmpty()) copy(unit = unit) else null
    is Term.Minus -> of.takenIn(unit)?.let(Term::Minus)
    is Term.Two -> {
        val second = right.takenIn(unit)
        left.takenIn(unit)?.takeIf { second != null }?.let { Term.Two(sign, it, if (isSum) checkNotNull(second) else right) }
    }
}

/** This with [unit] for each number without one that is added to something that has one. */
private fun Term.withUnits(unit: String): Term = when (this) {
    is Term.Number -> this
    is Term.Minus -> Term.Minus(of.withUnits(unit))
    is Term.Two -> {
        val (a, b) = left.withUnits(unit) to right.withUnits(unit)
        if (isSum) {
            Term.Two(
                sign,
                if (b.isMeasured) a.bareIn(unit) else a,
                if (a.isMeasured) b.bareIn(unit) else b,
            )
        } else {
            Term.Two(sign, a, b)
        }
    }
}

private fun Term.bareIn(unit: String): Term = when {
    this is Term.Number && this.unit.isEmpty() -> copy(unit = unit)
    this is Term.Minus && of is Term.Number -> Term.Minus(of.bareIn(unit))
    else -> this
}

private val Term.isMeasured: Boolean
    get() = when (this) {
        is Term.Number -> unit.isNotEmpty()
        is Term.Minus -> of.isMeasured
        is Term.Two -> if (isSum || sign == '*') left.isMeasured || right.isMeasured else left.isMeasured && !right.isMeasured
    }

private fun Term.words(): String = when (this) {
    is Term.Number -> digits + (if (unit.isEmpty() || unit == Measure.Degrees.symbol) "" else " ") + unit
    is Term.Minus -> "-" + of.words().let { if (of is Term.Two) "($it)" else it }
    is Term.Two -> {
        fun part(term: Term, isRight: Boolean): String {
            val isLooser = term is Term.Two && ((term.isSum && !isSum) || (isRight && term.isSum == isSum))
            return term.words().let { if (isLooser) "($it)" else it }
        }
        "${part(left, false)} $sign ${part(right, true)}"
    }
}

/** Reads numbers with their units, the four signs and brackets; what has more in it, as functions and powers, comes to null. */
private class TermReader(private val text: String) {
    private var at = 0

    fun whole(): Term? = sum()?.takeIf {
        skip()
        at == text.length
    }

    private fun sum(): Term? = several("+-−", ::product)

    private fun product(): Term? = several("*×·/÷", ::single)

    private fun several(signs: String, part: () -> Term?): Term? {
        var left = part() ?: return null
        while (true) {
            val sign = sign(signs) ?: return left
            left = Term.Two(PLAIN[sign] ?: sign, left, part() ?: return null)
        }
    }

    private fun single(): Term? {
        if (sign("-−") != null) return single()?.let(Term::Minus)
        if (sign("(") != null) return sum()?.takeIf { sign(")") != null }
        skip()
        val number = NUMBER.matchAt(text, at) ?: return null
        at = number.range.last + 1
        val unit = number.groupValues[2]
        if (unit.isNotEmpty() && Measure.all.none { it.named(unit) }) return null
        return Term.Number(number.groupValues[1], unit)
    }

    private fun skip() {
        while (at < text.length && text[at].isWhitespace()) at++
    }

    private fun sign(signs: String): Char? {
        skip()
        return text.getOrNull(at)?.takeIf { it in signs }?.also { at++ }
    }

    private companion object {
        val NUMBER = Regex("""((?:\d+[.,]?\d*|[.,]\d+)(?:[eE][+-]?\d+)?)\s*([\p{L}°"″'′%]*)""")
        val PLAIN = mapOf('−' to '-', '×' to '*', '·' to '*', '÷' to '/')
    }
}

private const val SUM = "Sum"

/** Up to so many millimetres or degrees apart, a size and its sum are the same. */
private const val SAME_VALUE = 1e-6
