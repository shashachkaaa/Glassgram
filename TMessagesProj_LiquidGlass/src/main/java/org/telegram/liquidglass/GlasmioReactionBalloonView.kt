package org.telegram.liquidglass

import android.content.Context
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.GlasmioReactionBalloon

/**
 * The reactions picker's background as Glasmio's Tapback balloon ([GlasmioReactionBalloon]):
 * the pill and the tail's round lobes as one piece of its RegularMedium glass, joined by the
 * balloon's bridges. The picker keeps its own layout, motion and reactions; it hands its pill and
 * lobes over on every frame ([setGeometry]) and draws the balloon under them ([drawInto]).
 *
 * As [LiquidButtonView], the view lives out of sight (gone) in the root of its owner's window
 * ([attach]) and is measured, placed and drawn by its owner.
 */
class GlasmioReactionBalloonView(context: Context) : AbstractComposeView(context) {

    /** What is under the picker, with (0, 0) at the owner's top-left corner. */
    fun interface Source {
        fun draw(canvas: Canvas)
    }

    @Immutable
    private data class Geometry(
        val pill: Rect,
        val lobes: List<Pair<Offset, Float>>,
        val smoothness: Float,
        val referenceHeight: Float,
    )

    private val slot = WindowRootSlot(this)
    private val overflow = (OVERFLOW_DP * context.resources.displayMetrics.density).toInt()
    private val sourceChanges = BackdropSourceChanges()

    private var sourceState by mutableStateOf<Source?>(null)
    private var darkState by mutableStateOf(false)
    private var accentState by mutableIntStateOf(0)
    private var geometryState by mutableStateOf<Geometry?>(null)
    private var backdropTick by mutableIntStateOf(0)

    private var hostWidth = 0
    private var hostHeight = 0

    init {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        visibility = View.GONE
    }

    fun setSource(source: Source?) {
        if (sourceState === source) return
        sourceState = source
        sourceChanges.notifyChanged()
    }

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
        // Compose's dp, in the host's space, which reaches past the owner by the overflow
        val d = resources.displayMetrics.density
        val o = overflow.toFloat()
        fun dp(px: Float) = px / d
        val next = Geometry(
            Rect(dp(pillLeft + o), dp(pillTop + o), dp(pillRight + o), dp(pillBottom + o)),
            listOf(
                Offset(dp(lobe1X + o), dp(lobe1Y + o)) to dp(lobe1Radius).coerceAtLeast(0f),
                Offset(dp(lobe2X + o), dp(lobe2Y + o)) to dp(lobe2Radius).coerceAtLeast(0f),
            ),
            dp(smoothness),
            dp(referenceHeight),
        )
        if (next != geometryState) geometryState = next
    }

    /** Puts the view, out of sight, in the root of [owner]'s window; call when the owner is attached. */
    fun attach(owner: View) = slot.attach(owner)

    /** Takes the view out of the window's root on the main thread's next turn. */
    fun detach() = slot.detach()

    /**
     * Draws the balloon over an owner [width] by [height] px, at (0, 0) of [canvas] in the
     * owner's coordinates; false when it can't yet (no window or composition, a software canvas),
     * and the owner draws its old background instead.
     */
    fun drawInto(canvas: Canvas, width: Int, height: Int): Boolean {
        if (!isAttachedToWindow || !canvas.isHardwareAccelerated || width <= 0 || height <= 0 ||
            geometryState == null || sourceState == null) {
            return false
        }
        if (width != hostWidth || height != hostHeight || isLayoutRequested) {
            hostWidth = width
            hostHeight = height
            measure(
                View.MeasureSpec.makeMeasureSpec(width + 2 * overflow, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height + 2 * overflow, View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, width + 2 * overflow, height + 2 * overflow)
        }
        Snapshot.withoutReadObservation { backdropTick++ }
        sourceChanges.notifyChanged()
        Snapshot.sendApplyNotifications()
        canvas.save()
        canvas.translate(-overflow.toFloat(), -overflow.toFloat())
        draw(canvas)
        canvas.restore()
        return true
    }

    override fun onAttachedToWindow() {
        ComposeOwners.install(this)
        super.onAttachedToWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (canvas.isHardwareAccelerated) {
            super.dispatchDraw(canvas)
        }
    }

    private val backdrop = object : Backdrop {
        override val isCoordinatesDependent: Boolean = true
        override fun observeSourceChanges(observer: () -> Unit): () -> Unit =
            sourceChanges.observe(observer)

        override fun DrawScope.drawBackdrop(
            density: Density,
            coordinates: LayoutCoordinates?,
            layerBlock: (GraphicsLayerScope.() -> Unit)?
        ) {
            backdropTick
            val source = sourceState ?: return
            val o = overflow.toFloat()
            translate(o, o) {
                drawIntoCanvas { source.draw(it.nativeCanvas) }
            }
        }
    }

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

        /** The balloon's bridges and lens want Android 13's runtime shaders. */
        @JvmStatic
        fun isSupported(): Boolean =
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
    }
}
