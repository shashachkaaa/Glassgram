package org.telegram.liquidglass

import android.content.Context
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioPopoverPointerDepth
import io.github.neoruaa.glasmio.ui.GlasmioPopoverSurface

/**
 * A Telegram hint's bubble as Glasmio's popover surface ([GlasmioPopoverSurface]): its body
 * and its pointer in one contour under the popover's navigation glass. The hint keeps its text,
 * icons, layout and motion; it hands its body and pointer over ([setGeometry]) and draws the
 * surface under them ([drawInto]).
 */
class GlasmioPopoverView(context: Context) : OwnerDrawnGlassView(context, OVERFLOW_DP) {

    @Immutable
    private data class Geometry(
        val left: Float, val top: Float, val width: Float, val height: Float,
        val side: Int, val pointerOffset: Float, val radius: Float, val capsuleHeight: Float,
    )

    private var darkState by mutableStateOf(true)
    private var fillState by mutableStateOf(0)
    private var geometryState by mutableStateOf<Geometry?>(null)

    fun setDark(dark: Boolean) {
        darkState = dark
    }

    /** The surface's coat over the glass, in the hint's color; 0 for the popover's own. */
    fun setFillColor(color: Int) {
        fillState = color
    }

    /**
     * The bubble, in px in the owner's coordinates: its body, the side of its pointer (0 none, 1
     * top, 2 bottom, 3 left, 4 right) and the pointer's tip along that side, from the body's
     * start; its corners, and the height up to which it is a capsule.
     */
    fun setGeometry(left: Float, top: Float, right: Float, bottom: Float, side: Int, pointer: Float,
                    radius: Float, capsuleHeight: Float) {
        val d = resources.displayMetrics.density
        val next = Geometry(toDp(left), toDp(top), (right - left) / d, (bottom - top) / d, side,
            pointer / d, radius / d, capsuleHeight / d)
        if (next != geometryState) {
            geometryState = next
            redrawOwnerSoon()
        }
    }

    override fun hasContent(): Boolean = geometryState != null

    @Composable
    override fun Content() {
        val g = geometryState ?: return
        val depth = GlasmioPopoverPointerDepth
        val fill = fillState
        GlasmioTheme(isDark = darkState, appearance = GlasmioAppearanceStore.appearance(context)) {
            GlasmioPopoverSurface(
                pointerSide = g.side,
                pointerOffset = g.pointerOffset,
                radius = g.radius.dp,
                capsuleHeight = g.capsuleHeight.dp,
                backdrop = backdrop,
                fill = if (fill != 0) Color(fill) else null,
                // The surface reaches past the body by the pointer's depth on every side
                modifier = Modifier
                    .absoluteOffset(g.left.dp - depth, g.top.dp - depth)
                    .size(g.width.dp + depth * 2, g.height.dp + depth * 2),
            )
        }
    }

    companion object {
        /** Room around the hint for the popover's shadow and pointer. */
        const val OVERFLOW_DP = 32

        @JvmStatic
        fun isSupported(): Boolean = OwnerDrawnGlassView.isSupported()
    }
}
