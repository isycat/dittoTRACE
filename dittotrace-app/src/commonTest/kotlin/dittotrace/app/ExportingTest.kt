package dittotrace.app

import dittotrace.board.fabrication.StartPoint
import dittotrace.export.ExportKind
import dittotrace.export.ExportPresets
import dittotrace.model.Layer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExportingTest {
    private suspend fun looked(asked: Exporting): ExportPlan {
        asked.read()
        asked.lookAhead()
        assertNull(asked.problem)
        return assertNotNull(asked.plan)
    }

    private fun asked() = Exporting(SmallDesign.document(), ExportChoices())

    @Test
    fun gerbersAreOfTheLayersThatAreOn() = runTest {
        val asked = asked()
        val all = looked(asked).files.mapNotNull { it.layer }
        assertEquals(all.size, all.map(::nameOf).distinct().size)
        assertTrue(Layer.FRONT_COPPER in all && Layer.EDGE_CUTS in all)
        asked.set { copy(layers = layers.filterTo(HashSet()) { it.name != "COPPER" }) }
        assertEquals(all.filter { !it.isCopper }, looked(asked).files.mapNotNull { it.layer })
        assertTrue(asked.file.name.endsWith(" gerber.zip"))
    }

    @Test
    fun aTypedNameIsForOneKindOfFileOnly() = runTest {
        val asked = asked()
        asked.file.rename("for the shop?.zip")
        assertEquals("for the shop.zip", asked.file.name)
        asked.file.rename("order")
        assertEquals("order.zip", asked.file.name)
        asked.turnTo(ExportPage.MODEL)
        assertTrue(asked.file.name.endsWith(".step"))
    }

    @Test
    fun theWholeSetHasFoldersAndSingleFilesDoNot() = runTest {
        val asked = asked()
        asked.turnTo(ExportPage.WHOLE_SET)
        assertTrue(looked(asked).files.all { '/' in it.path })
        asked.turnTo(ExportPage.PLACEMENT)
        assertEquals(1, looked(asked).files.size)
        assertFalse('/' in looked(asked).files.single().path)
    }

    @Test
    fun aChangedPresetIsKeptAsOnesOwn() {
        val choices = ExportChoices()
        choices.choose(ExportPresets.PCBWAY.name)
        assertFalse(choices.isChanged)
        choices.settings = choices.settings.copy(start = StartPoint.SHEET)
        assertTrue(choices.isChanged && choices.isShipped)
        choices.copy()
        assertFalse(choices.isChanged || choices.isShipped)
        choices.rename("Shop")
        assertEquals("Shop", choices.preset)
        assertEquals(StartPoint.SHEET, choices.settings.start)
        choices.remove()
        assertEquals(ExportPresets.DITTOTRACE.name, choices.preset)
        assertFalse(choices.isChanged)
    }

    @Test
    fun aDesignWithoutABoardHasItsPartsList() = runTest {
        val asked = Exporting(DesignType.untitled(), ExportChoices())
        assertEquals(ExportPage.PARTS, asked.page)
        assertEquals(1, looked(asked).files.size)
        asked.set { copy(files = files + ExportKind.MODEL) }
        asked.turnTo(ExportPage.WHOLE_SET)
        assertEquals(1, looked(asked).files.size)
    }

    @Test
    fun packagesHaveTheirShortNames() {
        assertEquals("0402", packageOf("Capacitor_SMD:C_0402_1005Metric"))
        assertEquals("Radial", packageOf("Capacitor_THT:CP_Radial_D10.0mm_P5.00mm"))
        assertEquals("SOIC-8", packageOf("Package_SO:SOIC-8_3.9x4.9mm_P1.27mm"))
    }
}
