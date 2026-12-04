package io.github.neoruaa.glasmio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isFinite
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** Draw the Android button above the shrinking glass until the source window takes over. */
@Composable
internal fun ClosingHostMenuAnchor(image: ImageBitmap, boundsOnScreen: Rect, opacity: () -> Float) {
    var popupOrigin by remember { mutableStateOf<Offset?>(null) }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { popupOrigin = it.localToScreen(Offset.Zero) }) {
        val origin = popupOrigin?.takeIf { it.isFinite } ?: return@Canvas
        if (boundsOnScreen.isEmpty) return@Canvas
        val topLeft = boundsOnScreen.topLeft - origin
        drawImage(
            image = image,
            dstOffset = IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()),
            dstSize = IntSize(boundsOnScreen.width.roundToInt(), boundsOnScreen.height.roundToInt()),
            alpha = opacity(),
        )
    }
}
