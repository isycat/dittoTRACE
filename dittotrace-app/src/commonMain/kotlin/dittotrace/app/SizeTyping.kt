package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.Sums
import com.isycat.compose.ditto.Worked

/** The sizes that are typed for what [sketcher] draws now, one after the other in one field that a digit opens. */
internal class SizeTyping(private val sketcher: Sketcher) {
    private var texts: Map<Int, String> by mutableStateOf(emptyMap())

    /** Which size the field is for, or null while none is typed. */
    var active: Int? by mutableStateOf(null)
        private set

    val text: String get() = texts[active].orEmpty()
    val isWrong: Boolean get() = texts.any { (index, text) -> text.isNotBlank() && valueOf(index, text) == null }
    private val count: Int get() = sketcher.sizes.count { it.isTyped }

    fun has(size: Int): Boolean = size == active || !texts[size].isNullOrBlank()

    /** Opens the field with the first sign that is typed, or with Tab. Whether it did. */
    fun keyed(event: KeyEvent): Boolean {
        if (!event.isPlain || count == 0) {
            return false
        }
        if (active != null) return commanded(event) || event.sign?.let { edit(text + it) } != null
        val sign = event.sign?.takeIf { it.isDigit() || it in ".(" }
        if (sign != null) {
            open()
            edit(sign.toString())
        } else if (event.key == Key.Tab) {
            active = if (event.isShiftPressed) count - 1 else 0
        }
        return active != null
    }

    /** Opens the field for the first size. */
    fun open() {
        active = 0
    }

    /** What a key does to the field but typing into it. Whether it did something. */
    fun commanded(event: KeyEvent): Boolean {
        val now = active
        if (event.type != KeyEventType.KeyDown || now == null) return false
        var isTaken = true
        when (event.key) {
            Key.Tab -> active = (now + if (event.isShiftPressed) -1 else 1).mod(count)
            Key.Enter, Key.NumPadEnter -> if (!isWrong) sketcher.apply()
            Key.Escape -> drop()
            Key.Backspace -> if (text.isEmpty()) back(now) else isTaken = false
            else -> isTaken = false
        }
        return isTaken
    }

    /** Takes [new] as what the field says. A comma goes on to the next size. */
    fun edit(new: String) {
        val now = active ?: return
        val parts = new.split(',')
        if (now + parts.lastIndex >= count) return
        texts = texts + parts.mapIndexed { index, part -> now + index to part }
        active = now + parts.lastIndex
        if (texts.values.all { it.isEmpty() }) return drop()
        val values = texts.mapNotNull { (index, text) -> valueOf(index, text)?.let { index to it } }.toMap()
        sketcher.typeAll(
            values,
            values.keys.mapNotNull { index ->
                keptSum(texts.getValue(index), unitOf(index))?.let { index to it }
            }.toMap(),
        )
    }

    /** With nothing left to take away, the field goes back to the size before, or closes. */
    private fun back(now: Int) = if (now == 0 || texts.values.all { it.isEmpty() }) drop() else active = now - 1

    private fun drop() {
        texts = emptyMap()
        active = null
        sketcher.typeAll(emptyMap())
    }

    /** What [text] comes to for the size at [index], sums and units among it. A length is more than nothing. */
    private fun valueOf(index: Int, text: String): Double? {
        val unit = unitOf(index)
        val worked = SUMS.work(text, unit) as? Worked.Value ?: return null
        return worked.value.takeIf { unit === Measure.Degrees || it > 0.0 }
    }

    private fun unitOf(index: Int): Measure = if (sketcher.sizes.getOrNull(index)?.isAngle == true) Measure.Degrees else Measure.Millimetres

    private companion object {
        val SUMS = Sums()
    }
}

/** Whether a key goes down by itself, or with Shift. */
private val KeyEvent.isPlain: Boolean
    get() = type == KeyEventType.KeyDown && !isCtrlPressed && !isAltPressed && !isMetaPressed

private val KeyEvent.sign: Char? get() = utf16CodePoint.takeIf { it in FIRST_SIGN..LAST_SIGN }?.toChar()

internal val KeyEvent.isEscape: Boolean get() = type == KeyEventType.KeyDown && key == Key.Escape

private const val FIRST_SIGN = 33
private const val LAST_SIGN = 126
