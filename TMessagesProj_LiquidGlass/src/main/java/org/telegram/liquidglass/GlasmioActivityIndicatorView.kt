package org.telegram.liquidglass

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator

/**
 * Glasmio's activity indicator ([GlasmioProgressIndicator]: the ticking spokes of UIKit's) for
 * a Telegram spinner to draw in its own canvas ([drawInto]) in place of its arc. The spinner
 * redraws on every frame, which shows each tick.
 */
class GlasmioActivityIndicatorView(context: Context) : OwnerDrawnGlassView(context, 0) {

    private val colorState = mutableIntStateOf(0xFF8E8E93.toInt())
    private val sizeState = mutableFloatStateOf(26f)

    init {
        setSource { }
    }

    fun setColor(color: Int) {
        colorState.intValue = color
    }

    /** The indicator's size, in px. */
    fun setIndicatorSize(px: Float) {
        sizeState.floatValue = px / resources.displayMetrics.density
    }

    override fun hasContent(): Boolean = true

    @Composable
    override fun Content() {
        val color = Color(colorState.intValue)
        GlasmioTheme(
            isDark = false,
            colors = defaultGlassColors(false, Color(0xFF0088FF)),
            appearance = GlasmioAppearanceStore.appearance(context),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                GlasmioProgressIndicator(color = color, size = sizeState.floatValue.dp)
            }
        }
    }

    companion object {
        @JvmStatic
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
