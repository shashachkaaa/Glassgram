package org.telegram.liquidglass

import android.content.Context
import android.graphics.Canvas
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import io.github.neoruaa.glasmio.glass.render.Backdrop

/**
 * Glasmio's native switch hosted in an Android view. The toggle is 63x28dp; the view is larger by
 * [OVERFLOW_DP] on every side so the swelling thumb is not cut off.
 */
class LiquidToggleView(context: Context) : AbstractComposeView(context) {

    fun interface Listener {
        /** The user asked for [checked]; call [setChecked] to accept it. */
        fun onToggle(checked: Boolean)
    }

    private var listener: Listener? = null
    private var checkedState by mutableStateOf(false)
    private var accentColorState by mutableIntStateOf(0xFF34C759.toInt())
    private var trackColorState by mutableIntStateOf(0x33787878)
    private var materialColorState by mutableIntStateOf(0xFFFFFFFF.toInt())
    private var syncTickState by mutableIntStateOf(0)
    private var animateState = true

    init {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        clipChildren = false
        clipToPadding = false
    }

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    /** Only the cell's material is sampled, like the Glasmio grouped-list demo.
     * The native switch combines it with its own clipped track backdrop.
     * Never record sibling views into the small thumb lens. */
    fun setBackdropColor(color: Int) {
        materialColorState = color
    }

    fun setChecked(checked: Boolean, animated: Boolean) {
        animateState = animated && isAttachedToWindow
        checkedState = checked
    }

    fun isChecked(): Boolean = checkedState

    fun setColors(accent: Int, track: Int) {
        accentColorState = accent
        trackColorState = track
    }

    /** Moves the thumb back to [isChecked] after the owner turned a change down. */
    fun resync() {
        syncTickState++
    }

    override fun onAttachedToWindow() {
        ComposeOwners.install(this)
        super.onAttachedToWindow()
    }

    /**
     * A software canvas (a picture of the screen, like the chats list's blur under a chat's
     * preview) can't take the glass's shaders, so the glass is left out of it.
     */
    override fun dispatchDraw(canvas: Canvas) {
        if (canvas.isHardwareAccelerated) {
            super.dispatchDraw(canvas)
        }
    }

    @Composable
    override fun Content() {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val dark = Color(trackColorState).alpha > .28f
            val accent = Color(accentColorState)
            val colors = remember(dark, accent) { defaultGlassColors(dark, accent) }
            val material = Color(materialColorState).copy(alpha = 1f)
            val materialBackdrop = remember(material) {
                object : Backdrop {
                    override val isCoordinatesDependent = false
                    override fun DrawScope.drawBackdrop(density: Density, coordinates: LayoutCoordinates?,
                        layerBlock: (GraphicsLayerScope.() -> Unit)?) {
                        drawRect(material)
                    }
                }
            }
            GlasmioTheme(isDark = dark, colors = colors, appearance = GlasmioAppearanceStore.appearance(context)) {
                key(syncTickState) {
                    GlasmioSwitch(
                        checked = checkedState,
                        onCheckedChange = { listener?.onToggle(it) },
                        backdrop = materialBackdrop,
                        onTintColor = Color(accentColorState),
                    )
                }
            }
        }
    }

    companion object {
        const val WIDTH_DP = 63
        const val HEIGHT_DP = 28
        const val OVERFLOW_DP = 14

        /** The toggle's glass needs RenderEffect. */
        @JvmStatic
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
}
