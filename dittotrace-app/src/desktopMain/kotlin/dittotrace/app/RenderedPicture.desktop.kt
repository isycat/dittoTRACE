package dittotrace.app

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale

@Composable
internal actual fun RenderedPicture(picture: Picture, modifier: Modifier) {
    val pictures = remember { BoardPictures() }
    DisposableEffect(pictures) { onDispose { pictures.close() } }
    pictures.problem?.let { return NothingDrawn(it, modifier) }
    val drawn = remember(picture) { pictures.draw(picture) }
    drawn?.let {
        DisposableEffect(it) { onDispose { pictures.free(it) } }
        Image(it, contentDescription = null, modifier, contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Medium)
    }
}
