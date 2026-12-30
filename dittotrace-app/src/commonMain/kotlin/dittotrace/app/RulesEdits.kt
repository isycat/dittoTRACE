package dittotrace.app

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.Tone
import dittotrace.board.Board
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

/** A field for a [length] in nanometres. */
@Composable
internal fun RowScope.RuleLength(name: String, length: Int?, width: Dp? = LENGTH, least: Int = 1, word: String = "", onSet: (Int) -> Unit) =
    NumberField(
        length?.let { it / FlatEye.BOARD_UNITS },
        { value -> (value * FlatEye.BOARD_UNITS).roundToInt().let { if (it >= least) onSet(it) } },
        name,
        if (width == null) Modifier.weight(1f) else Modifier.width(width),
        unit = Measure.Millimetres,
        step = STEP,
        decimals = DECIMALS,
        word = word,
    )

/** A setting that is a [length], and [usual] until someone changes it. */
internal fun lengthSetting(name: String, length: Int, usual: Int, least: Int = 1, onSet: (Int) -> Unit) = Setting(
    name,
    default = inWords(usual).takeIf { length != usual },
    onDefault = { onSet(usual) },
) { RuleLength(name, length, least = least, onSet = onSet) }

/** Some [lengths] in nanometres as "0.5 / 0.3 mm". */
internal fun inWords(vararg lengths: Int): String =
    lengths.joinToString(" / ", postfix = " mm") { "${it / FlatEye.BOARD_UNITS}".removeSuffix(".0") }

/** How wide a field for a length is. */
internal val LENGTH = 96.dp
private const val STEP = 0.01

/** The copper of an inner layer is told to a tenth of a micrometre. */
private const val DECIMALS = 4
