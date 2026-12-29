package dittotrace.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SearchFindsTest {
    private val document = SmallDesign.document().also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }

    @Test
    fun netsAreFoundAndChosenOnTheBoard() {
        document.side = DesignDocument.Side.BOARD
        val found = netsFound(document)
        assertEquals(listOf("A", "B"), found.map { it.title })
        found.first().run()
        assertEquals(setOf(document.openBoard!!.view.board.nets.find("/A")), document.tools.choice.nets)
    }

    @Test
    fun aLaserViaIsFoundByItsUsualName() {
        usualTerms(document).single { "microvia" in it.title && "Laser" in it.title }.run()
        assertEquals(PutKind.LASER_VIA, document.tools.put?.kind)
        assertTrue(usualTerms(document).any { "DRC" in it.title })
    }

    @Test
    fun whatOnlyMenusAndToolsHaveIsFoundOnce() {
        document.side = DesignDocument.Side.BOARD
        val found = entriesFound(document)
        assertEquals(found.size, found.map { it.title }.distinct().size)
        found.single { it.title == "Keep-out area" }.run()
        assertEquals(PutKind.KEEP_OUT, document.tools.put?.kind)
        found.single { it.title == "Add a block" }.run()
        assertTrue(document.tools.job is BlockJob)
        assertTrue(found.none { it.title == "Route a track" })
    }
}
