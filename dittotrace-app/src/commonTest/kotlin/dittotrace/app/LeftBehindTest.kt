package dittotrace.app

import dittotrace.board.FileModel
import dittotrace.board.Footprint
import dittotrace.board.edited
import dittotrace.project.ImportedProject
import dittotrace.project.NotCarried
import kotlinx.coroutines.test.runTest
import toolkit.files.systemFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LeftBehindTest {
    private val document = SmallDesign.document(SmallDesign.pair())
        .also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }

    @Test
    fun modelsThatAreNowhereAreToldWithTheirParts() = runTest {
        val board = checkNotNull(document.openBoard).view.board
        val models = board.edited {
            board.items.forEach { handle, item ->
                if (item is Footprint) set(handle, item.copy(models = listOf(FileModel("\${KICAD9_3DMODEL_DIR}/R_0402.step"))))
            }
        }
        document.tools.choice.keep("Models", models)
        val read = ImportedProject(
            document.project,
            listOf(NotCarried("a.kicad_sch", "The sheet shows itself")),
            others = listOf("doc/"),
            outside = listOf("/nowhere/logo.png"),
            missing = listOf("extra.pretty"),
        )
        val left = LeftBehind.by(read, systemFiles)
        assertEquals(2, left.models.values.single())
        assertEquals(listOf("extra.pretty", "/nowhere/logo.png"), left.files)
        document.leftBehind = left
        left.tell(document)
        assertEquals(null, document.leftBehind, "It is told once")
        assertTrue(LeftBehindJob(document, left).isOfDesign)
    }
}
