package dittotrace.app

import dittotrace.yaml.LayerWords
import kotlin.math.roundToLong

/**
 * A line of a file as its places, its numbers before any word, and what each word says: nothing for one that stands alone.
 * So `110.5,78 turned 90 locked` is at one place, turned by 90 and locked.
 */
internal class FileLine private constructor(val places: List<String>, val sizes: List<String>, val words: Map<String, List<String>>) {
    /** Its places to a thousandth of a millimetre, as the app shows them, with those on the way of an arc. */
    val where: String? get() = said { number -> number.toDoubleOrNull()?.let { "${(it * THOUSAND).roundToLong() / THOUSAND}" } ?: number }

    /** The same with all digits. */
    val whereExactly: String? get() = said { it }

    private fun said(number: (String) -> String) = places.takeIf { it.isNotEmpty() }?.joinToString(" to ") { place ->
        place.split(',').joinToString(", ", postfix = " mm") { number(it).removeSuffix(".0") }
    }

    companion object {
        private const val THOUSAND = 1000.0

        fun of(text: String): FileLine {
            val places = ArrayList<String>()
            val sizes = ArrayList<String>()
            val words = LinkedHashMap<String, ArrayList<String>>()
            var last = ""
            var isChoice = false
            for (token in text.split(' ').filter { it.isNotEmpty() }) {
                val isNumber = token.trimStart('~', '-').firstOrNull()?.isDigit() == true
                val isPlace = isNumber && ',' in token && last !in PAIRS
                when {
                    isPlace -> places += token.removePrefix("~")
                    last.isEmpty() && isNumber -> sizes += token
                    isNumber || isChoice || isAnswer(token) -> words.getValue(last) += token
                    else -> {
                        last = token
                        words.getOrPut(token, ::ArrayList)
                    }
                }
                isChoice = token == last && !isChoice && token in CHOICES
            }
            return FileLine(places, sizes, words)
        }

        private fun isAnswer(token: String) = token.split('/').all {
            it == "yes" || it == "no" || it == "-" || it == "true" || it == "false"
        }

        /** Words that another word says something about. */
        private val CHOICES = setOf(
            "as", "joins", "corners", "islands", "edge", "pattern", "style", "border-style", "fill", "shape", "kind", "spare", "color",
            "fill-color", "border-color", "unused-rings", "on", "text", "unit", "unit-shown", "frame", "model", "start", "end",
        )

        /** Words followed by a width and a height, which look like a place. */
        private val PAIRS = setOf("sized", "size", "margin", "start-size", "end-size")
    }
}

/** The layer that [word] is in files, as the person knows it, or null where it is none. */
internal fun layerWords(word: String): String? = LayerWords.find(word)?.let(::nameOf)

/** [number] as files have it with the unit of what the [word] before it says. */
internal fun measured(word: String, number: String): String = when {
    number.trimStart('-').firstOrNull()?.isDigit() != true -> layerWords(number)
        ?: number.replace('-', ' ').replaceFirstChar(Char::uppercase)
    word in DEGREES -> "$number°"
    word in PLAIN -> number
    ',' in number -> "${number.replace(",", " × ")} mm"
    else -> "$number mm"
}

private val DEGREES = setOf("turned")
private val PLAIN = setOf("priority", "scale", "scaled", "opacity", "share", "paste-share", "spacing", "smoothing", "value")
