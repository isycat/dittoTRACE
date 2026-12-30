package dittotrace.app.sketch

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

/** [text] with each unit after a number smaller and close to it, as in "20 mm + 4 mm = 24". */
internal fun sizeWords(text: String): AnnotatedString = buildAnnotatedString {
    var done = 0
    for (unit in UNIT.findAll(text)) {
        // The digit before it is a part of what was found.
        append(text.substring(done, unit.range.first + 1))
        append(NARROW_SPACE)
        withStyle(SMALL) { append(unit.groupValues[1]) }
        done = unit.range.last + 1
    }
    append(text.substring(done))
}

private val UNIT = Regex("""\d\s*(mm|cm|km|µm|um|m|in|ft|pt)(?![\p{L}\d])""")
private const val NARROW_SPACE = '\u202f'
private val SMALL = SpanStyle(fontSize = 0.8.em)
