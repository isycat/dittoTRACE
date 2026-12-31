package dittotrace.app

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SettingsAside
import com.isycat.compose.ditto.TextArea
import dittotrace.board.Footprint
import dittotrace.files.Json
import dittotrace.files.netClasses
import dittotrace.model.Layer
import dittotrace.model.Severity
import dittotrace.painting.FlatEye
import dittotrace.project.boardSettings
import kotlin.math.roundToInt

/** The rule [at] of the person's own [rules], in fields, or as text where they can't say it. */
internal fun ownRuleAside(design: DesignDocument, rules: OwnRules, at: Int): SettingsAside {
    val sight = design.rules.checks
    val rule = rules.rules[at]
    val form = RuleForm.of(rule, design::layersNamed)
    val isText = sight.isText || form == null
    fun set(changed: OwnRule) {
        val all = rules.rules.with(at, changed.copy(isOn = rule.isOn))
        if (all != rules.rules) design.change("Change ${rule.name}", design.withRules(rules.with(all)))
    }
    return SettingsAside(
        rule.name,
        { sight.open(null) },
        actions = {
            IconButton(DittoIcons.Code, "Write it as text", {
                sight.isText = !isText
            }, on = isText, enabled = form != null, why = "it can only be written as text")
        },
    ) {
        if (isText || form == null) RuleText(design, rule, { set(it) }) else PropertyRows { RuleFields(design, form) { set(it.rule) } }
    }
}

@Composable
private fun RuleText(design: DesignDocument, rule: OwnRule, onSet: (OwnRule) -> Unit) {
    // What can't be read is not taken over, as the board would then lose all of its rules.
    var draft by remember(rule.text) { mutableStateOf(rule.text) }
    TextArea(
        draft,
        {
            draft = it
            val written = OwnRule(it.trim())
            if (written.fault(design::layersNamed) == null) onSet(written)
        },
        "Rule",
        Modifier.fillMaxWidth(),
        most = MOST_LINES,
        error = OwnRule(draft.trim()).fault(design::layersNamed),
        code = true,
    )
}

@Composable
private fun RuleFields(design: DesignDocument, form: RuleForm, onSet: (RuleForm) -> Unit) {
    val parts = remember(design.openBoard) { design.partNames() }
    val groups = remember(design.project) { design.groupNames() }
    val nets = remember(design.openBoard) { design.netNames() }
    fun firstOf(scope: RuleScope) = when (scope) {
        RuleScope.ALL -> ""
        RuleScope.GROUP -> groups.first()
        RuleScope.NET -> nets.first()
    }
    Pick(
        "Rule for",
        RuleSubject.entries.filter {
            it != RuleSubject.NO_TRACKS || parts.isNotEmpty()
        }.map { Option(it, it.title) },
        form.subject,
    ) {
        onSet(form.forSubject(it, parts))
    }
    PropertyRow(if (form.subject.hasMost) "Range" else "At least") {
        LimitField(form, form.least, "At least") { onSet(form.copy(least = it)) }
        if (form.subject.hasMost) LimitField(form, form.most, "At most") { onSet(form.copy(most = it)) }
    }
    if (form.subject == RuleSubject.NO_TRACKS) {
        Pick("Part", parts.named(form.target), form.target) { onSet(form.copy(target = it)) }
    } else {
        val scopes = RuleScope.entries.filter { it != RuleScope.NET || nets.isNotEmpty() || form.scope == it }
        Pick("Applies to", scopes.map { Option(it, it.title) }, form.scope) { onSet(form.copy(scope = it, target = firstOf(it))) }
        if (form.scope == RuleScope.GROUP) Pick("Group", groups.named(form.target), form.target) { onSet(form.copy(target = it)) }
        if (form.scope == RuleScope.NET) Pick("Net", nets.named(form.target), form.target) { onSet(form.copy(target = it)) }
    }
    val copper = design.openBoard?.painting?.copper ?: listOf(Layer.FRONT_COPPER, Layer.BACK_COPPER)
    val layers = listOf(Option("", "Any")) + copper.map { Option(it.fileName, nameOf(it)) }
    Pick(
        "Layer",
        if (layers.any {
                it.value == form.layer
            }
        ) {
            layers
        } else {
            layers + Option(form.layer, form.layer)
        },
        form.layer,
    ) { onSet(form.copy(layer = it)) }
    PropertyRow("If broken") {
        LevelChoice(if (form.isError) Severity.ERROR else Severity.WARNING, canBeOff = false) {
            onSet(
                form.copy(
                    isError =
                    it == Severity.ERROR,
                ),
            )
        }
    }
}

/** This rule for something else. What only the other one had is left out. */
private fun RuleForm.forSubject(subject: RuleSubject, parts: List<String>): RuleForm {
    val isOther = subject.isCount != this.subject.isCount
    val limited = copy(subject = subject, most = most.takeIf { subject.hasMost && !isOther }, least = least.takeIf { !isOther })
    val full = when {
        limited.least != null || limited.most != null -> limited
        subject.isCount -> limited.copy(most = USUAL_VIAS)
        else -> limited.copy(least = USUAL_SIZE)
    }
    val wasNear = this.subject == RuleSubject.NO_TRACKS
    return when {
        subject == RuleSubject.NO_TRACKS && !wasNear -> full.copy(scope = RuleScope.ALL, target = parts.first())
        subject != RuleSubject.NO_TRACKS && wasNear -> full.copy(target = "")
        else -> full
    }
}

@Composable
private fun <T> Pick(name: String, options: List<Option<T>>, chosen: T, onChoose: (T) -> Unit) = PropertyRow(name) {
    SelectField(options, chosen, onChoose, name, Modifier.weight(1f))
}

/** One end of the range of [form]. It can be left out while the other is there. */
@Composable
private fun RowScope.LimitField(form: RuleForm, value: Int?, name: String, onSet: (Int?) -> Unit) {
    val unit = if (form.subject.isCount) 1.0 else FlatEye.BOARD_UNITS
    val canBeOut = form.least != null && form.most != null
    NumberField(
        value?.let { it / unit } ?: 0.0,
        { if (it >= 0) onSet((it * unit).roundToInt()) },
        name,
        Modifier.weight(1f),
        unit = if (form.subject.isCount) null else Measure.Millimetres,
        step = if (form.subject.isCount) 1.0 else STEP,
        decimals = if (form.subject.isCount) 0 else DECIMALS,
        placeholder = "None",
        onBlank = if (canBeOut) ({ onSet(null) }) else null,
    )
}

/** These names to choose from, with [chosen] even where nothing has that name any more. */
private fun List<String>.named(chosen: String) = (if (chosen in this) this else this + chosen).map { Option(it, it.removePrefix("/")) }

private fun DesignDocument.partNames(): List<String> =
    openBoard?.view?.board?.all<Footprint>()?.map { it.reference }.orEmpty().filter { it.isNotEmpty() }.distinct().sorted().toList()

private fun DesignDocument.netNames(): List<String> = openBoard?.view?.board?.nets?.let { nets ->
    buildList { nets.table.forEach { _, net -> if (net.name.isNotEmpty()) add(net.name) } }.sorted()
}.orEmpty()

private fun DesignDocument.groupNames(): List<String> {
    val settings = board?.let(project::boardSettings) ?: project.head.settings
    val classes = (settings["net_settings"] as? Json.Object)?.let(::netClasses)
    return listOf("Default") + classes?.classes?.keys.orEmpty().sorted()
}

private const val MOST_LINES = 24
private const val STEP = 0.05
private const val DECIMALS = 3
private const val USUAL_VIAS = 2
private const val USUAL_SIZE = 200_000
