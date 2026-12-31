package dittotrace.app

import dittotrace.schematic.checks.CheckSettings
import dittotrace.schematic.checks.SchematicChecks
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals

class SampleTest {
    /** Whoever starts from a sample starts from one without faults. */
    @Test
    fun samplesAreFinished() {
        for (sample in Sample.entries) {
            val design = sample.open(null)
            val schematic = checkNotNull(OpenSchematic.of(design.project))
            val open = OpenBoard.of(design.project, checkNotNull(design.board))
            assertEquals(emptyList(), schematic.check(SchematicChecks(ComputerClock), CheckSettings()).map { it.text }, sample.title)
            assertEquals(0, open.missing.size, sample.title)
            assertEquals(true, design.untitled)
        }
    }

    @Test
    fun aProjectGoesByItsDirectory() {
        assertEquals("small", nameOf(FilePath.of("/boards/small/project.dittotrace")))
        assertEquals("motor driver", nameOf(FilePath.of("/boards/motor driver.dittotrace")))
    }
}
