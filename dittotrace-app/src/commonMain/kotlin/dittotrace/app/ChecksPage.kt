package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import dittotrace.board.rules.layers
import dittotrace.files.Json
import dittotrace.model.LayerSet
import dittotrace.model.Severity
import dittotrace.project.Project
import dittotrace.project.boardRules
import dittotrace.project.boardSettings
import dittotrace.project.withBoardSettings

/** What the page of checks shows: which of the person's own rules. */
internal class ChecksSight {
    /** Which rule is open, counted from the first. */
    var rule: Int? by mutableStateOf(null)

    /** Whether the open rule is shown as it is written. */
    var isText: Boolean by mutableStateOf(false)

    /** Which rule's name is being typed. */
    var naming: Int? by mutableStateOf(null)

    fun open(rule: Int?) {
        this.rule = rule
        isText = false
    }
}

/** The rules that were written for the board in the view. */
internal val DesignDocument.ownRules: OwnRules get() = OwnRules.read(board?.let(project::boardRules))

/** This design's project with other [rules] of the person's own. */
internal fun DesignDocument.withRules(rules: OwnRules): Project =
    board?.let { project.withBoardSettings(it, project.boardSettings(it), rules.text()) } ?: project

/** The layers that a rule means by [name]. */
internal fun DesignDocument.layersNamed(name: String): LayerSet = openBoard?.rules?.facts?.layers(name) ?: LayerSet.ALL_COPPER

/** What is looked for in the design, and how grave it is. */
@Composable
internal fun checksPage(design: DesignDocument): SettingsPage {
    val page = RulesPage.CHECKS
    val sight = design.rules.checks
    val board = if (design.board ==
        null
    ) {
        emptyList()
    } else {
        BOARD_CHECKS.map { it.section(design, design.boardLevels, design.hasOpenRules, design::withBoard) }
    }
    val rules = design.ownRules
    val open = sight.rule?.takeIf { it in rules.rules.indices && design.hasOpenRules }
    return SettingsPage(
        page.name,
        page.title,
        page.icon(),
        (
            board + ownRules(design, rules).takeIf { design.board != null } +
                SHEET_CHECKS.section(design, design.sheetLevels, isOpen = true, design::withSheets)
            ).filterNotNull(),
        onReset = { design.change("Restore the checks", design.withAllReset()) },
        aside = open?.let { ownRuleAside(design, rules, it) },
    )
}

/** The project with every check as grave as it is before anyone sets it. */
private fun DesignDocument.withAllReset(): Project {
    fun reset(settings: Json.Object, groups: List<CheckGroup>) = groups.flatMap { it.rows }.fold(settings) { all, row -> row.reset(all) }
    val sheets = withSheets { reset(it, listOf(SHEET_CHECKS)) }
    val board = board?.takeIf { hasOpenRules } ?: return sheets
    return sheets.withBoardSettings(board, reset(sheets.boardSettings(board), BOARD_CHECKS))
}

/** This group of checks with its [levels]. A change of the settings becomes one of the project by [with]. */
private fun CheckGroup.section(
    design: DesignDocument,
    levels: Map<String, Severity>,
    isOpen: Boolean,
    with: ((Json.Object) -> Json.Object) -> Project,
) = SettingsSection(
    title,
    rows.map { row ->
        val isChanged = isOpen && row.isChanged(levels)
        Setting(
            row.name,
            row.about,
            default = if (isChanged) row.default.title else null,
            onDefault = { design.change("Restore ${row.name}", with(row::reset)) },
        ) {
            LevelChoice(row.level(levels), isOpen) { level -> design.change("Change ${row.name}", with { row.set(it, level) }) }
        }
    },
)

private val Severity.title: String
    get() = when (this) {
        Severity.ERROR -> "Error"
        Severity.WARNING -> "Warning"
        else -> "Off"
    }

/** How grave something is. A rule of the person's own has a switch, so that none [canBeOff] here. */
@Composable
internal fun LevelChoice(level: Severity, isOpen: Boolean = true, canBeOff: Boolean = true, onChoose: (Severity) -> Unit) {
    fun ink(of: Severity, color: Color) = if (level == of) color else Color.Unspecified
    SegmentedChoice(
        listOfNotNull(
            Choice(Severity.ERROR, "Error", DittoIcons.Error, color = ink(Severity.ERROR, Ditto.colors.error), enabled = isOpen),
            Choice(Severity.WARNING, "Warning", DittoIcons.Warning, color = ink(Severity.WARNING, Ditto.colors.warning), enabled = isOpen),
            if (canBeOff) Choice(Severity.IGNORED, "Off", enabled = isOpen) else null,
        ),
        level,
        onChoose,
    )
}

private fun ownRules(design: DesignDocument, rules: OwnRules): SettingsSection {
    fun keep(name: String, all: List<OwnRule>) = design.change(name, design.withRules(rules.with(all)))
    val sight = design.rules.checks
    fun add() {
        val name = (1..rules.rules.size + 1).map {
            if (it ==
                1
            ) {
                "New rule"
            } else {
                "New rule $it"
            }
        }.first { name -> rules.rules.none { it.name == name } }
        keep("Add a rule", rules.rules + RuleForm(name, least = NEW_GAP).rule)
        sight.open(rules.rules.size)
    }
    return SettingsSection("Your own rules", action = {
        Button("Add a rule", { add() }, icon = DittoIcons.Add, enabled = design.hasOpenRules, tip = design.whyClosed)
    }) {
        if (rules.rules.isEmpty()) return@SettingsSection EmptyState("No rules of your own yet")
        ItemList(
            rules.rules.mapIndexed { at, rule ->
                val form = RuleForm.of(rule, design::layersNamed)
                val fault = if (form == null) rule.fault(design::layersNamed) else null
                val icon = if (fault == null) TraceIcons.Rules else DittoIcons.Warning
                val color = if (fault == null) Color.Unspecified else Ditto.colors.warning
                ListItem(at, rule.name, icon = icon, on = rule.isOn, about = fault ?: form?.words ?: "Written as text", color = color)
            },
            sight.rule,
            sight::open,
            Modifier.renameKey(sight.rule != null && design.hasOpenRules) { sight.naming = sight.rule },
            onSwitch = { at, on ->
                if (design.hasOpenRules) {
                    keep(
                        if (on) "Switch on a rule" else "Switch off a rule",
                        rules.rules.with(at, rules.rules[at].copy(isOn = on)),
                    )
                }
            },
            menu = { at ->
                listOf(
                    MenuItem("Rename", DittoIcons.Edit, keys = "F2", enabled = design.hasOpenRules, why = design.whyClosed) {
                        sight.naming =
                            at
                    },
                    MenuItem("Delete", DittoIcons.Delete, enabled = design.hasOpenRules, why = design.whyClosed, deletes = true) {
                        sight.open(null)
                        keep("Delete a rule", rules.rules.filterIndexed { each, _ -> each != at })
                    },
                )
            },
            naming = sight.naming,
            onName = { at, name ->
                sight.naming = null
                if (!name.isNullOrBlank()) keep("Rename a rule", rules.rules.with(at, rules.rules[at].named(name)))
            },
        )
    }
}

/** This list with [rule] in the place [at]. */
internal fun List<OwnRule>.with(at: Int, rule: OwnRule): List<OwnRule> = mapIndexed { each, old -> if (each == at) rule else old }

private const val NEW_GAP = 200_000
