package dittotrace.app

import dittotrace.board.BoardShape
import dittotrace.board.Group
import dittotrace.model.Layer
import dittotrace.schematic.Drawing
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DrawingJobTest {
    /** A line of 20 mm on one layer and one of 10 mm on another. */
    private val dxf = DrawingFile("Edge.DXF") {
        (
            "0 SECTION 2 HEADER 9 \$INSUNITS 70 4 0 ENDSEC 0 SECTION 2 ENTITIES " +
                "0 LINE 8 cut 10 100 20 0 11 120 21 0 0 LINE 8 notes 10 100 20 0 11 100 21 10 0 ENDSEC 0 EOF"
            ).replace(' ', '\n').encodeToByteArray()
    }
    private val svg = DrawingFile("Logo.svg") {
        """<svg width="10mm" height="5mm" viewBox="0 0 10 5"><rect width="10" height="5"/></svg>""".encodeToByteArray()
    }

    private fun opened() = SmallDesign.document().also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }

    @Test
    fun linesBecomeTheOutlineWhereTheFileHasThem() = runTest {
        val design = opened()
        val shapes = { design.openBoard!!.view.board.all<BoardShape>().toList() }
        val before = shapes().size
        val project = design.project
        val job = DrawingJob(design, dxf)
        job.wish = job.wish.copy(layer = Layer.EDGE_CUTS, byHand = false, without = setOf("notes"))
        job.take(job.wish)
        assertEquals(listOf("cut", "notes"), job.layers)
        assertEquals(20_000_000, job.taken!!.box.width.toInt() - 100_000)
        assertEquals(100_000_000 - 50_000, job.taken!!.box.left)
        job.apply()
        assertEquals(before + 1, shapes().size)
        design.undo.undo()
        assertTrue(design.project === project)
    }

    @Test
    fun aPictureIsFilledPrintInOneStep() = runTest {
        val design = opened()
        val job = DrawingJob(design, svg)
        assertEquals(Layer.FRONT_SILK, job.wish.layer)
        job.wish = job.wish.copy(scale = 2.0)
        job.take(job.wish)
        assertTrue(job.canApply)
        assertEquals(20_000_000, job.taken!!.box.width.toInt())
        job.put(Layer.BACK_SILK)
        assertTrue(job.wish.isMirrored)
        job.apply()
        assertTrue(design.tools.choice.isInHand)
        // Put back, it goes from the board again.
        design.tools.choice.putBack()
        assertFalse(design.openBoard!!.view.board.all<Group>().any { it.name == "Logo" })
    }

    @Test
    fun whatMakesNoSenseIsSaid() = runTest {
        val job = DrawingJob(SmallDesign.document(), DrawingFile("Broken.svg") { "<html".encodeToByteArray() })
        job.take(job.wish)
        assertEquals("Broken.svg could not be read", job.notices.first())
        assertFalse(job.canApply)
    }

    @Test
    fun aSheetTakesOneToo() = runTest {
        val design = Sample.entries.first().open(null)
        design.side = DesignDocument.Side.SCHEMATIC
        val open = OpenSchematic.of(design.project)!!
        design.sheets.read = open.sheet(open.placeShown(design.sheets)!!.path)
        val job = DrawingJob(design, dxf)
        assertTrue(job.isOnSheet)
        job.take(job.wish)
        assertEquals(200_000, job.taken!!.box.width.toInt())
        job.apply()
        assertEquals(2, design.sheetTools.choice.chosen.filterIsInstance<Drawing>().size)
    }
}
