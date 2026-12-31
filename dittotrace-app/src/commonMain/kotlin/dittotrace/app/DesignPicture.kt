package dittotrace.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Icon
import dittotrace.geometry.Box
import dittotrace.painting.BoardType
import dittotrace.painting.FlatEye
import dittotrace.painting.FlatPainting
import dittotrace.painting.Showing
import dittotrace.project.Project
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import toolkit.files.FilePath
import toolkit.files.FileStore

/** Small pictures of designs in files, each made once for a state of its file. */
internal object DesignPictures {
    private class Made(val at: Long?, val picture: ImageBitmap?)

    private val made = HashMap<FilePath, Made>()
    private val turn = Mutex()

    /** That of the design in [file], or null where it can't be read or is empty. */
    suspend fun of(files: FileStore, file: FilePath): ImageBitmap? = withContext(Background) {
        // One after the other, so that the page can be used meanwhile.
        turn.withLock {
            yield()
            val at = attempt { files.modified(file) }.getOrNull()
            made[file]?.takeIf { it.at == at }?.let { return@withLock it.picture }
            attempt { pictureOf(readDesign(files, file)) }.getOrNull().also { made[file] = Made(at, it) }
        }
    }

    /** The front of the first board, or the first sheet of a design without one. */
    internal fun pictureOf(project: Project): ImageBitmap? {
        val board = project.head.boards.firstOrNull() ?: return OpenSchematic.of(project)?.let { schematic ->
            val sheet = schematic.schematic.hierarchy.places.firstOrNull()?.let { schematic.sheet(it.path) } ?: return null
            drawn(sheet.painting, sheet.painting.triangles().corners(), sheet.painting.box, FlatEye.SHEET_UNITS)
        }
        val open = OpenBoard.of(project, board)
        return drawn(
            open.painting,
            open.painting.triangles(
                Showing(colours = LayerTints.OF_COMPUTER.colours, hiddenTypes = setOf(BoardType.PART_NAMES, BoardType.COURTYARDS)),
            ).corners(),
            open.view.box,
            FlatEye.BOARD_UNITS,
        )
    }

    private fun drawn(painting: FlatPainting, triangles: FloatArray, box: Box, units: Double): ImageBitmap? {
        if (box.width <= 0 || box.height <= 0) return null
        val eye = FlatEye.around(box, WIDTH, HEIGHT, units = units)
        val bitmap = ImageBitmap(WIDTH, HEIGHT)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { isAntiAlias = true }

        fun corner(i: Int) = Offset(
            ((triangles[i] + painting.fromX - eye.x) / eye.scale + WIDTH / 2.0).toFloat(),
            ((triangles[i + 1] + painting.fromY - eye.y) / eye.scale + HEIGHT / 2.0).toFloat(),
        )
        var path = Path()
        for (at in triangles.indices step TRIANGLE) {
            path.addTriangle(corner(at), corner(at + CORNER), corner(at + 2 * CORNER))
            val next = at + TRIANGLE
            if (next < triangles.size && (0 until COLOUR).all { triangles[at + PLACE + it] == triangles[next + PLACE + it] }) continue
            val (red, green, blue, opacity) = List(COLOUR) { triangles[at + PLACE + it] }
            paint.color = Color(red, green, blue, opacity)
            canvas.drawPath(path, paint)
            path = Path()
        }
        return bitmap
    }

    /** All of them turn the same way, so that none takes out what another covers too. */
    private fun Path.addTriangle(a: Offset, b: Offset, c: Offset) {
        val isTurned = (b.x - a.x) * (c.y - a.y) < (b.y - a.y) * (c.x - a.x)
        moveTo(a.x, a.y)
        for (next in if (isTurned) listOf(c, b) else listOf(b, c)) lineTo(next.x, next.y)
        close()
    }

    /** Twice what a card of the start page has room for, for sharp screens. */
    private const val WIDTH = 464
    private const val HEIGHT = 260
    private const val PLACE = 3
    private const val COLOUR = 4
    private const val CORNER = PLACE + COLOUR
    private const val TRIANGLE = 3 * CORNER
}

/** What the design in [file] looks like, or [icon] until that is known and where it can't be. */
@Composable
internal fun DesignPicture(files: FileStore, file: FilePath, icon: ImageVector) {
    val picture by produceState<ImageBitmap?>(null, file) { value = DesignPictures.of(files, file) }
    picture?.let { Image(it, null, Modifier.fillMaxSize()) } ?: Icon(icon, null, tint = Ditto.colors.primary)
}
