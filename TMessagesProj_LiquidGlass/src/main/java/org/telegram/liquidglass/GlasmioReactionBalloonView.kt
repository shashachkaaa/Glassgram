package org.telegram.liquidglass

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.ui.GlasmioReactionBalloon

/**
 * The reactions picker's background as Glasmio's Tapback balloon ([GlasmioReactionBalloon]):
 * the pill and the tail's round lobes as one piece of its RegularMedium glass, joined by the
 * balloon's bridges. The picker keeps its own layout, motion and reactions; it hands its pill and
 * lobes over on every frame ([setGeometry]) and draws the balloon under them ([drawInto]).
 */
class GlasmioReactionBalloonView(context: Context) : OwnerDrawnGlassView(context, OVERFLOW_DP) {

    @Immutable
    private data class Geometry(
        val pill: Rect,
        val lobes: List<Pair<Offset, Float>>,
        val smoothness: Float,
        val referenceHeight: Float,
    )

    private var darkState by mutableStateOf(false)
    private var accentState by mutableIntStateOf(0)
    private var geometryState by mutableStateOf<Geometry?>(null)

    fun setDark(dark: Boolean) {
        darkState = dark
    }

    fun setAccentColor(color: Int) {
        accentState = color
    }

    /**
     * The balloon, in px in the owner's coordinates: its pill, two lobes (centers and radii; a
     * radius of 0 leaves one out), how smoothly they join and the picker's full height.
     */
    fun setGeometry(
        pillLeft: Float, pillTop: Float, pillRight: Float, pillBottom: Float,
        lobe1X: Float, lobe1Y: Float, lobe1Radius: Float,
        lobe2X: Float, lobe2Y: Float, lobe2Radius: Float,
        smoothness: Float, referenceHeight: Float,
    ) {
        val d = resources.displayMetrics.density
        val next = Geometry(
            Rect(toDp(pillLeft), toDp(pillTop), toDp(pillRight), toDp(pillBottom)),
            listOf(
                Offset(toDp(lobe1X), toDp(lobe1Y)) to (lobe1Radius / d).coerceAtLeast(0f),
                Offset(toDp(lobe2X), toDp(lobe2Y)) to (lobe2Radius / d).coerceAtLeast(0f),
            ),
            smoothness / d,
            referenceHeight / d,
        )
        if (next != geometryState) {
            geometryState = next
            redrawOwnerSoon()
        }
    }

    override fun hasContent(): Boolean = geometryState != null

    @Composable
    override fun Content() {
        val geometry = geometryState ?: return
        val dark = darkState
        val accent = if (accentState != 0) Color(accentState) else Color(0xFF0088FF)
        GlasmioTheme(
            isDark = dark,
            colors = defaultGlassColors(dark, accent),
            appearance = GlasmioAppearanceStore.appearance(context)
        ) {
            GlasmioReactionBalloon(
                pill = geometry.pill,
                lobes = geometry.lobes,
                smoothness = geometry.smoothness,
                referenceHeight = geometry.referenceHeight,
                backdrop = backdrop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    companion object {
        /** Room around the picker for the balloon's shadow. */
        const val OVERFLOW_DP = 32

        @JvmStatic
        fun isSupported(): Boolean = OwnerDrawnGlassView.isSupported()
    }
}
