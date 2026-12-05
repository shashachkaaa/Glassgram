package org.telegram.liquidglass

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.ui.GlasmioListSwipeAction
import io.github.neoruaa.glasmio.ui.GlasmioSwipeActionStyle

/**
 * A Telegram row's swipe action as Glasmio's ([GlasmioListSwipeAction]: its colored capsule
 * with a white symbol and the caption under it), drawn by the row in the gap its swipe opens
 * ([drawInto], over the whole row). The capsule stands 16dp in from the row's end and grows to
 * [setStretch]'s width once letting go would act, as a full swipe does.
 */
class GlasmioSwipeActionView(context: Context) : OwnerDrawnGlassView(context, 0) {

    private val symbolState = mutableStateOf("archivebox")
    private val labelState = mutableStateOf("")
    private val colorState = mutableIntStateOf(0xFF8E8E93.toInt())
    private val darkState = mutableStateOf(false)
    private val widthState = mutableFloatStateOf(STANDARD_WIDTH_DP)

    init {
        setSource { }
    }

    fun setAction(symbol: String, label: String, color: Int, dark: Boolean) {
        symbolState.value = symbol
        labelState.value = label
        colorState.intValue = color
        darkState.value = dark
    }

    /** The capsule's width, in px; at most the standard 60dp's below it. */
    fun setStretch(px: Float) {
        widthState.floatValue = (px / resources.displayMetrics.density).coerceAtLeast(STANDARD_WIDTH_DP)
    }

    override fun hasContent(): Boolean = true

    @Composable
    override fun Content() {
        val dark = darkState.value
        GlasmioTheme(
            isDark = dark,
            colors = defaultGlassColors(dark, Color(0xFF0088FF)),
            appearance = GlasmioAppearanceStore.appearance(context),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                GlasmioListSwipeAction(
                    systemName = symbolState.value,
                    onClick = {},
                    containerColor = Color(colorState.intValue),
                    modifier = Modifier.padding(end = 16.dp).width(widthState.floatValue.dp),
                    label = labelState.value,
                    style = GlasmioSwipeActionStyle.SymbolAndLabelTall,
                )
            }
        }
    }

    companion object {
        /** The width of Glasmio's tall swipe action. */
        const val STANDARD_WIDTH_DP = 60f

        @JvmStatic
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
