package dittotrace.app

import dittotrace.model.LayerSet
import dittotrace.model.Severity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OwnRulesTest {
    private val pairs = RuleForm("USB pair gap", RuleSubject.PAIR_GAP, 150_000, 200_000, RuleScope.GROUP, "USB", isError = false)
    private val quiet = RuleForm("Keep the crystal quiet", RuleSubject.NO_TRACKS, 2_000_000, target = "Y1")

    @Test
    fun `Rules say in words what they ask for`() {
        assertEquals("Gap between 0.15 and 0.2 mm, nets in USB", pairs.words)
        assertEquals("No tracks within 2 mm of Y1", quiet.words)
        assertEquals("At least 0.3 mm, nets in Power", RuleForm("x", RuleSubject.WIDTH, 300_000, null, RuleScope.GROUP, "Power").words)
    }

    @Test
    fun `Fields and text say the same`() {
        for (form in listOf(pairs, quiet, RuleForm("Vias", RuleSubject.VIAS, null, 2, RuleScope.NET, "/CLK"))) {
            assertNull(form.rule.fault { LayerSet.ALL })
            assertEquals(form, RuleForm.of(form.rule) { LayerSet.ALL })
        }
        assertNull(RuleForm.of(OwnRule("(rule \"x\" (constraint clearance (min 1mm)) (condition \"A.Type == 'Via'\"))")) { LayerSet.ALL })
        assertNotNull(OwnRule("(rule \"x\" (constraint nonsense))").fault { LayerSet.ALL })
    }

    @Test
    fun `Rules that are off keep their place through the project's file`() {
        val design = SmallDesign.document()
        val text = OwnRules.read(
            "(version 1)\n# Mine\n",
        ).with(listOf(quiet.rule.copy(isOn = false), pairs.rule, quiet.named("Last").copy(isOn = false))).text()
        val read = OwnRules.read(text)
        assertEquals(
            listOf("Keep the crystal quiet" to false, "USB pair gap" to true, "Last" to false),
            read.rules.map {
                it.name to it.isOn
            },
        )
        design.change("Rules", design.withRules(read))
        assertEquals(read.rules, design.ownRules.rules)
        assertEquals(text, design.ownRules.text())
    }

    private fun RuleForm.named(name: String) = rule.named(name)

    @Test
    fun `A check is as grave as it is set and goes back to what it was`() {
        val design = SmallDesign.document()
        val row = BOARD_CHECKS[1].rows[2]
        assertEquals(Severity.WARNING, row.level(design.boardLevels))
        design.change("Set", design.withBoard { row.set(it, Severity.ERROR) })
        assertEquals(Severity.ERROR, row.level(design.boardLevels))
        assertEquals(true, row.isChanged(design.boardLevels))
        design.change("Back", design.withBoard(row::reset))
        assertEquals(false, row.isChanged(design.boardLevels))
        val name = SHEET_CHECKS.rows[2]
        design.change("Set", design.withSheets { name.set(it, Severity.IGNORED) })
        assertEquals(Severity.IGNORED, name.level(design.sheetLevels))
    }
}
