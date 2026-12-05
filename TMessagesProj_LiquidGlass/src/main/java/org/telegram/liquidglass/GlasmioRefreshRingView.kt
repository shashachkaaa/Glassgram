package org.telegram.liquidglass

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AbstractComposeView
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.scaffold.GlasmioRefreshReveal
import io.github.neoruaa.glasmio.scaffold.GlasmioRefreshRing

/**
 * Glasmio's pull-to-refresh ring ([GlasmioRefreshRing]) for a Telegram list that runs its own
 * pull: the list's layout hands over how far its content is pulled ([setPull]) and whether it
 * refreshes ([setRefreshing]); the ring reveals, spins and leaves as UIKit's refresh control.
 * Put it over the list, its top at the top of the gap the pull opens; it takes no touches.
 */
class GlasmioRefreshRingView(context: Context) : AbstractComposeView(context) {

    private val pullState = mutableFloatStateOf(0f)
    private val refreshingState = mutableStateOf(false)
    private val stiffnessState = mutableFloatStateOf(5f)
    private val colorState = mutableIntStateOf(0)
    private val darkState = mutableStateOf(false)

    /** How far the content is pulled down, in px. */
    fun setPull(px: Float) {
        pullState.floatValue = px / revealPx()
    }

    /**
     * Starts or stops the spin. [releaseVelocity] is how fast the pull was let go, in px a second,
     * for the ring's pop as UIKit springs it.
     */
    fun setRefreshing(refreshing: Boolean, releaseVelocity: Float) {
        if (refreshing && !refreshingState.value) {
            val pointsPerMillis = Math.abs(releaseVelocity) / (resources.displayMetrics.density * 1000f)
            stiffnessState.floatValue = (pointsPerMillis * 48.333333f).coerceIn(5f, 150f)
        }
        refreshingState.value = refreshing
    }

    fun setColors(color: Int, dark: Boolean) {
        colorState.intValue = color
        darkState.value = dark
    }

    /** The pull, in px, at which letting go refreshes. */
    fun revealPx(): Float = GlasmioRefreshReveal.value * resources.displayMetrics.density

    override fun onAttachedToWindow() {
        ComposeOwners.install(this)
        super.onAttachedToWindow()
    }

    @Composable
    override fun Content() {
        val dark = darkState.value
        GlasmioTheme(
            isDark = dark,
            colors = defaultGlassColors(dark, Color(0xFF0088FF)),
            appearance = GlasmioAppearanceStore.appearance(context),
        ) {
            val color = colorState.intValue.let { if (it != 0) Color(it) else LocalGlassColors.current.content }
            Box(Modifier.fillMaxSize()) {
                GlasmioRefreshRing(
                    distanceFraction = { pullState.floatValue },
                    isRefreshing = refreshingState.value,
                    releaseStiffness = stiffnessState.floatValue,
                    modifier = Modifier.align(Alignment.TopCenter),
                    color = color,
                )
            }
        }
    }

    companion object {
        @JvmStatic
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
