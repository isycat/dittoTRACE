package dittotrace.app

import dittotrace.model.LibraryId
import dittotrace.project.Project
import dittotrace.project.renamed
import dittotrace.project.withNewBoard
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** The libraries of a design can be far larger than it is, so an edit is not to have them read again. */
class PartFilesTest {
    private val files = PartFiles()

    private fun footprint(name: String, x: Int = 0) =
        """(footprint "$name" (layer "F.Cu") (pad "1" smd rect (at $x 0) (size 1 1) (layers "F.Cu")))""".encodeToByteArray()

    private val project = Project.empty("Small").withFile("mine.pretty/A.kicad_mod", footprint("A"))
        .withFile("mine.pretty/B.kicad_mod", footprint("B"))
    private val a = LibraryId("mine", "A")
    private val b = LibraryId("mine", "B")

    @Test
    fun anEditElsewhereLeavesThePartsAsTheyAre() {
        val before = files.of(project)
        assertEquals(setOf(a, b), before.footprints.keys)
        assertSame(before, files.of(project.withNewBoard("Board").renamed("Other").withFile("notes.txt", byteArrayOf(1))))
    }

    @Test
    fun onlyAChangedFileIsReadAgain() {
        val before = files.of(project).footprints
        val after = files.of(project.withFile("mine.pretty/B.kicad_mod", footprint("B", 2))).footprints
        assertSame(before[a], after[a])
        assertEquals(2_000_000, after.getValue(b).pads.single().at.x)
        assertEquals(setOf(a), files.of(project.withFile("mine.pretty/B.kicad_mod", null)).footprints.keys)
    }

    @Test
    fun severalThatAskAtOnceGetTheSame() = runTest {
        val design = SmallDesign.document()
        val asked = List(3) {
            async {
                design.shelf.take(design.project)
                design.shelf.libraries
            }
        }.awaitAll()
        assertEquals(1, asked.distinctBy { checkNotNull(it).first() }.size)
        design.shelf.look()
        design.shelf.take(design.project)
        assertNotSame(asked.first(), design.shelf.libraries)
    }
}
