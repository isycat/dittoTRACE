package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.Switch
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.asSettingWide
import dittotrace.board.Board
import dittotrace.board.BoardSetup
import dittotrace.files.Json
import dittotrace.files.netClasses
import dittotrace.files.toJson
import dittotrace.nets.NetClasses
import dittotrace.painting.FlatEye
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.boardSettings
import dittotrace.project.withBoard
import dittotrace.project.withBoardSettings
import dittotrace.project.withSettings
import toolkit.ui.Notice
import kotlin.math.roundToInt

/**
 * What the pages of rules show of the board [of] the design, and what they change of it, each as one step that can be undone. Without a
 * board that is what all of them share.
 */
internal class RulesEdits(val design: DesignDocument, private val of: ProjectBoard? = design.board) {
    /** What the board in the view goes by, or what all boards share where there is none. */
    val settings: Json.Object = of?.let(design.project::boardSettings) ?: design.project.head.settings

    val board: Board? get() = of?.let(design.project::readBoard)

    val classes: NetClasses by lazy { netClasses(settings[NET_SETTINGS] as? Json.Object ?: Json.Object(emptyMap())) }

    /** Puts [changed] in the place of the settings, and does what is [also] a part of that step. */
    fun change(name: String, changed: Json.Object, also: (Project) -> Project = { it }) {
        if (changed == settings || isRefused()) return
        val project = design.project
        design.change(name, also(of?.let { project.withBoardSettings(it, changed) } ?: project.withSettings(changed)))
    }

    fun change(name: String, changed: NetClasses, also: (Project) -> Project = { it }) =
        change(name, settings.with(NET_SETTINGS, changed.toJson()), also)

    /** Puts [changed] in the place of the board. The copper of its areas follows once it is shown. */
    fun change(name: String, changed: Board) {
        val of = of ?: return
        if (changed !== board && !isRefused()) design.change(name, design.project.withBoard(of, changed, filled = false))
    }

    /** Whether the board is locked, of which the person is told. */
    private fun isRefused(): Boolean {
        val isLocked = of?.isLocked == true
        if (isLocked) design.context?.tell(Notice(IS_LOCKED, tone = Tone.Warning))
        return isLocked
    }

    /** Puts [changed] in the place of what the board says of all of it. */
    fun change(name: String, changed: BoardSetup) = board?.let { change(name, it.copy(setup = changed)) }

    /** Puts [changed] in the place of the board and [settings] in that of its settings, as one step. */
    fun change(name: String, changed: Board, settings: Json.Object) {
        val of = of ?: return
        if (isRefused()) return
        design.change(name, design.project.withBoard(of, changed, filled = false).withBoardSettings(of, settings))
    }

    /** The length at [path] in nanometres, which the file has in millimetres. */
    fun length(path: String): Int? = settings.number(path)?.let { (it * FlatEye.BOARD_UNITS).roundToInt() }

    fun set(name: String, path: String, length: Int) = change(name, settings.with(path, millimetres(length)))

    companion object {
        const val DESIGN = "board.design_settings"
        private const val NET_SETTINGS = "net_settings"

        fun millimetres(length: Int): Json = Json.Number("${length / FlatEye.BOARD_UNITS}")
    }
}

/** A field for a [length] in nanometres. What is typed counts where it is in the [range]. */
@Composable
internal fun RowScope.RuleLength(
    name: String,
    length: Int?,
    width: Dp? = LENGTH,
    range: IntRange = ABOVE_ZERO,
    word: String = "",
    onSet: (Int) -> Unit,
) = NumberField(
    length?.let { it / FlatEye.BOARD_UNITS },
    { value -> (value * FlatEye.BOARD_UNITS).roundToInt().let { if (it in range) onSet(it) } },
    name,
    if (width == null) Modifier.weight(1f) else Modifier.width(width),
    unit = Measure.Millimetres,
    step = STEP,
    decimals = DECIMALS,
    word = word,
)

/** The lengths that a thing can have, those that a gap can have, and those that one side can reach over another. */
internal val ABOVE_ZERO = 1..Int.MAX_VALUE
internal val FROM_ZERO = 0..Int.MAX_VALUE
internal val ANY_LENGTH = Int.MIN_VALUE..Int.MAX_VALUE

/** The fields of a setting, which are together as wide as those of all settings. */
@Composable
internal fun SettingFields(fields: @Composable RowScope.() -> Unit) =
    Row(Modifier.asSettingWide(), Arrangement.spacedBy(4.dp), content = fields)

/** A setting that is a [length], and [usual] until someone changes it. */
internal fun lengthSetting(name: String, length: Int, usual: Int, range: IntRange = ABOVE_ZERO, onSet: (Int) -> Unit) = Setting(
    name,
    default = inWords(usual).takeIf { length != usual },
    onDefault = { onSet(usual) },
) { SettingFields { RuleLength(name, length, null, range, onSet = onSet) } }

/** A setting of two lengths that belong together, which the [words] tell apart: the [first] and the [second], each with its usual one. */
internal fun lengthsSetting(
    name: String,
    words: Pair<String, String>,
    first: Pair<Int, Int>,
    second: Pair<Int, Int>,
    onSet: (Int, Int) -> Unit,
) = Setting(
    name,
    default = inWords(first.second, second.second).takeIf { first.first != first.second || second.first != second.second },
    onDefault = { onSet(first.second, second.second) },
) {
    SettingFields {
        RuleLength("$name ${words.first}", first.first, null, word = words.first) { onSet(it, second.first) }
        RuleLength("$name ${words.second}", second.first, null, word = words.second) { onSet(first.first, it) }
    }
}

/** A setting that is on or off, and as [usual] until someone changes it. */
internal fun switchSetting(name: String, isOn: Boolean, usual: Boolean = false, onSet: (Boolean) -> Unit) = Setting(
    name,
    default = (if (usual) "On" else "Off").takeIf { isOn != usual },
    onDefault = { onSet(usual) },
) { Switch(isOn, onSet, name) }

/** A setting that is one of a few [choices] beside each other, and [usual] until someone changes it. */
internal fun <T> choiceSetting(name: String, choices: List<Choice<T>>, chosen: T, usual: T, onSet: (T) -> Unit) = Setting(
    name,
    default = choices.find { it.value == usual }?.name.takeIf { chosen != usual },
    onDefault = { onSet(usual) },
) { ButtonGroup(choices, chosen, onSet) }

/** A setting that is one of a list of [options], and [usual] until someone changes it. */
internal fun <T> optionSetting(name: String, options: List<Option<T>>, chosen: T, usual: T, onSet: (T) -> Unit) = Setting(
    name,
    default = options.find { it.value == usual }?.name.takeIf { chosen != usual },
    onDefault = { onSet(usual) },
) { SelectField(options, chosen, onSet, name, Modifier.asSettingWide()) }

/** Some [lengths] in nanometres as "0.5 / 0.3 mm". */
internal fun inWords(vararg lengths: Int): String =
    lengths.joinToString(" / ", postfix = " mm") { "${it / FlatEye.BOARD_UNITS}".removeSuffix(".0") }

/** How wide a field for a length is. */
internal val LENGTH = 96.dp
private const val STEP = 0.01

/** The copper of an inner layer is told to a tenth of a micrometre. */
private const val DECIMALS = 4
