package org.telegram.liquidglass

import android.content.Context
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import io.github.neoruaa.glasmio.glass.render.Backdrop

/**
 * A piece of Glasmio glass a Telegram view draws under its own content: the view hands over what
 * is under it ([setSource]) and draws the glass in its own canvas ([drawInto]), which reaches
 * [overflowDp] past the owner for the glass's shadow. As [LiquidButtonView], it lives out of
 * sight (gone) in the root of its owner's window ([attach]), measured and placed by its owner.
 */
abstract class OwnerDrawnGlassView(context: Context, overflowDp: Int) : AbstractComposeView(context) {

    /** What is under the owner, with (0, 0) at its top-left corner. */
    fun interface Source {
        fun draw(canvas: Canvas)
    }

    private val slot = WindowRootSlot(this)
    protected val overflow = (overflowDp * context.resources.displayMetrics.density).toInt()
    private val sourceChanges = BackdropSourceChanges()

    private var sourceState by mutableStateOf<Source?>(null)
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

    private var owner: View? = null

    /** Puts the view, out of sight, in the root of [owner]'s window; call when the owner is attached. */
    fun attach(owner: View) {
        this.owner = owner
        slot.attach(owner)
    }

    /** Takes the view out of the window's root on the main thread's next turn. */
    fun detach() {
        owner = null
        slot.detach()
    }

    /**
     * The owner draws again on the next frame, after Compose has applied what changed: an owner
     * that stands still (a hint) is not redrawn by its own motion.
     */
    protected fun redrawOwnerSoon() {
        owner?.postInvalidateOnAnimation()
    }

    /** Whether there is what to draw: the owner's geometry was handed over. */
    protected abstract fun hasContent(): Boolean

    /**
     * Draws the glass over an owner [width] by [height] px, at (0, 0) of [canvas] in the owner's
     * coordinates; false when it can't yet (no window, a software canvas), and the owner draws its
     * old background instead.
     */
    fun drawInto(canvas: Canvas, width: Int, height: Int): Boolean {
        if (!isAttachedToWindow || !canvas.isHardwareAccelerated || width <= 0 || height <= 0 ||
            !hasContent() || sourceState == null) {
            return false
        }
        val margin = overflow.toFloat()
        @Suppress("DEPRECATION")
        if (canvas.quickReject(-margin, -margin, width + margin, height + margin, Canvas.EdgeType.AA)) return true
        if (width != hostWidth || height != hostHeight || isLayoutRequested) {
            hostWidth = width
            hostHeight = height
            measure(
                View.MeasureSpec.makeMeasureSpec(width + 2 * overflow, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height + 2 * overflow, View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, width + 2 * overflow, height + 2 * overflow)
        }
        if (childCount == 0) {
            // Not composed yet: the old background this frame, the glass on the next
            redrawOwnerSoon()
            return false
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

    /** What is under the owner, in this view's space (the owner's, moved by the overflow). */
    protected val backdrop = object : Backdrop {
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

    /** px in the owner's coordinates to dp in this view's space. */
    protected fun toDp(px: Float): Float = (px + overflow) / resources.displayMetrics.density

    companion object {
        /** Glasmio's navigation glass wants Android 13's runtime shaders. */
        @JvmStatic
        fun isSupported(): Boolean =
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
    }
}
