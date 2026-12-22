package org.telegram.liquidglass

import android.content.Context
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import io.github.neoruaa.glasmio.glass.render.Backdrop
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial

/**
 * Glasmio's caret loupe for text selection, in place of the system's magnifier: its Clear glass
 * capsule without frost, with its 8/24 dp edge refraction, [WIDTH_DP] by [HEIGHT_DP], showing what
 * lies [OFFSET_DP] below its middle at [MAGNIFICATION]x (GlasmioMagnifier at rest). Drawn by its
 * owner in its own canvas ([drawInto]) over the text, like [LiquidButtonView], which it lives as:
 * out of sight in the root of the owner's window, for its composition.
 */
class LiquidMagnifierView(context: Context) : AbstractComposeView(context) {

    /** What is under the magnifier, with (0, 0) at its top-left corner. */
    fun interface Source {
        fun draw(canvas: Canvas)
    }

    private val slot = WindowRootSlot(this)
    private var source: Source? = null
    private var backdropTick by mutableIntStateOf(0)
    private var drawnWidth = 0
    private var drawnHeight = 0

    init {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        visibility = View.GONE
    }

    fun setSource(source: Source?) {
        this.source = source
    }

    fun attach(owner: View) = slot.attach(owner)

    fun detach() = slot.detach()

    /** Draws the magnifier with its top-left corner at ([left], [top]); false when it can't yet. */
    fun drawInto(canvas: Canvas, left: Float, top: Float): Boolean {
        if (!isAttachedToWindow || !canvas.isHardwareAccelerated) {
            return false
        }
        val density = resources.displayMetrics.density
        val width = (WIDTH_DP * density).toInt()
        val height = (HEIGHT_DP * density).toInt()
        if (width != drawnWidth || height != drawnHeight || isLayoutRequested) {
            drawnWidth = width
            drawnHeight = height
            measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, width, height)
        }
        backdropTick++
        Snapshot.sendApplyNotifications()
        canvas.save()
        canvas.translate(left, top)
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

        override fun DrawScope.drawBackdrop(
            density: Density,
            coordinates: LayoutCoordinates?,
            layerBlock: (GraphicsLayerScope.() -> Unit)?
        ) {
            backdropTick
            val source = source ?: return
            // The point OFFSET_DP below the loupe's middle lands on its middle, magnified about
            // itself, as GlasmioMagnifier transforms its sample
            val anchor = Offset(size.width / 2f, size.height / 2f)
            val touch = Offset(anchor.x, anchor.y + OFFSET_DP * density.density)
            withTransform({
                translate(MAGNIFICATION * (anchor.x - touch.x), MAGNIFICATION * (anchor.y - touch.y))
                scale(MAGNIFICATION, MAGNIFICATION, pivot = anchor)
            }) {
                drawIntoCanvas { source.draw(it.nativeCanvas) }
            }
        }
    }

    @Composable
    override fun Content() {
        GlasmioTheme(appearance = GlasmioAppearanceStore.appearance(context)) {
            GlassSurface(
                modifier = Modifier.fillMaxSize(),
                backdrop = backdrop,
                shape = Capsule(),
                // Glasmio's loupe: the Clear edges without frosting the magnified glyphs
                material = NavigationGlassMaterial.Clear,
                frostRadius = 0.dp,
                preserveBackdropColors = true,
                refractionHeight = 8.dp,
                refractionAmount = 24.dp,
            ) {}
        }
    }

    companion object {
        /** Glasmio's loupe, 115 by 85 dp. */
        const val WIDTH_DP = 115
        const val HEIGHT_DP = 85

        /** How far below the loupe's middle what it shows is, dp. */
        const val OFFSET_DP = 75f

        /** Glasmio's loupe magnification. */
        const val MAGNIFICATION = 1.25f

        @JvmStatic
        fun isSupported(): Boolean = LiquidToggleView.isSupported()
    }
}
