package org.telegram.liquidglass

import android.content.Context
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import io.github.neoruaa.glasmio.glass.render.Backdrop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import org.telegram.liquidglass.catalog.InteractiveHighlight

/**
 * A Telegram button's glass as Glasmio draws it ([GlasmioViewButton]): its material, its press
 * highlight and its press deformation, drawn by the button's owner in its own canvas
 * ([drawInto]), under the content the owner draws itself, which follows the press with
 * [getContentScaleX] and the rest.
 *
 * The view needs a window for its composition but must not be drawn by a parent, as the owner
 * draws it in its place among its own drawing; so it lives out of sight (gone) in the root of
 * the owner's window ([attach]), and is measured and placed by [drawInto].
 */
class LiquidButtonView(context: Context) : AbstractComposeView(context) {

    /** What is under the button, with (0, 0) at its top-left corner. */
    fun interface Source {
        fun draw(canvas: Canvas)
    }

    /** The owner redraws: the press moved the button. */
    fun interface InvalidateListener {
        fun onInvalidate()
    }

    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private val highlight = InteractiveHighlight(scope)
    private val motion = GlasmioPressMotion()
    private val slot = WindowRootSlot(this)
    private var watchJob: Job? = null

    private var sourceState by mutableStateOf<Source?>(null)
    private var invalidateListener: InvalidateListener? = null
    private val redrawOwner = Runnable { invalidateListener?.onInvalidate() }

    private var themeDarkState by mutableStateOf(false)
    private var tintState by mutableIntStateOf(0)
    private var surfaceColorState by mutableIntStateOf(0)
    private var cornerRadiusState by mutableFloatStateOf(Float.POSITIVE_INFINITY)
    private var backdropTick by mutableIntStateOf(0)
    private val sourceChanges = BackdropSourceChanges()

    private var buttonWidth = 0
    private var buttonHeight = 0
    private val overflow = (OVERFLOW_DP * context.resources.displayMetrics.density).toInt()

    init {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        visibility = View.GONE
    }

    // GONE hosts are measured manually by drawInto. Do not compose controls that
    // are attached with their page but never actually drawn.
    override val shouldCreateCompositionOnAttachedToWindow: Boolean
        get() = false

    fun setSource(source: Source?) {
        if (sourceState === source) return
        sourceState = source
        sourceChanges.notifyChanged()
    }

    fun setInvalidateListener(listener: InvalidateListener?) {
        invalidateListener = listener
    }

    fun setThemeDark(dark: Boolean) { themeDarkState = dark }

    /** The filled buttons' color: Glasmio's Prominent glass in it; 0 for the Regular glass. */
    fun setTint(color: Int) {
        tintState = color
    }

    /** A solid surface instead of glass (opaque) or over it; 0 for none. */
    fun setSurfaceColor(color: Int) {
        surfaceColorState = color
    }

    /** px; infinite for a capsule. */
    fun setCornerRadius(radius: Float) {
        cornerRadiusState = radius
    }

    /* The press, fed by the owner from its own touches, in the button's coordinates */

    fun press(x: Float, y: Float) = highlight.press(Offset(x, y))

    fun move(x: Float, y: Float) = highlight.move(Offset(x, y))

    fun release() = highlight.release()

    fun isActive(): Boolean = highlight.isActive

    fun getPressProgress(): Float = highlight.pressProgress

    /** The press transform of a button of this size, scaled about its middle; read the getters after. */
    fun computeMotion(width: Float, height: Float) {
        motion.update(width, height, resources.displayMetrics.density, highlight.pressProgress, highlight.offset)
    }

    fun getContentScaleX(): Float = motion.scaleX

    fun getContentScaleY(): Float = motion.scaleY

    fun getContentTranslationX(): Float = motion.translationX

    fun getContentTranslationY(): Float = motion.translationY

    /** Puts the view, out of sight, in the root of [owner]'s window; call when the owner is attached. */
    fun attach(owner: View) = slot.attach(owner)

    /** Takes the view out of the window's root on the main thread's next turn, see [WindowRootSlot]. */
    fun detach() = slot.detach()

    /**
     * Draws the button with its top-left corner at ([left], [top]) of [canvas], [width] by
     * [height]; false when it can't be drawn yet (no window, a software canvas), and the owner
     * draws its old glass instead.
     */
    fun drawInto(canvas: Canvas, left: Float, top: Float, width: Int, height: Int): Boolean {
        if (!isAttachedToWindow || !canvas.isHardwareAccelerated || width <= 0 || height <= 0) {
            return false
        }
        // The surrounding overflow is part of the button's shadow and press animation.
        @Suppress("DEPRECATION")
        val clipped = canvas.quickReject(
            left - overflow, top - overflow, left + width + overflow, top + height + overflow,
            Canvas.EdgeType.AA
        )
        if (clipped) return true
        if (width != buttonWidth || height != buttonHeight || isLayoutRequested) {
            buttonWidth = width
            buttonHeight = height
            measure(
                View.MeasureSpec.makeMeasureSpec(width + 2 * overflow, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height + 2 * overflow, View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, width + 2 * overflow, height + 2 * overflow)
        }
        // A live backdrop follows its owner. A plain filled button has no pixels to refresh.
        if (sourceState != null) {
            Snapshot.withoutReadObservation { backdropTick++ }
            // Android's owner has a fresh capture or geometry; invalidate Glasmio's
            // retained optical layers as well as Compose's draw-state observation.
            sourceChanges.notifyChanged()
        }
        Snapshot.sendApplyNotifications()
        canvas.save()
        canvas.translate(left - overflow, top - overflow)
        draw(canvas)
        canvas.restore()
        return true
    }

    override fun onAttachedToWindow() {
        ComposeOwners.install(this)
        super.onAttachedToWindow()
        watchJob?.cancel()
        watchJob = scope.launch {
            snapshotFlow { highlight.pressProgress to highlight.offset }
                .collect { invalidateListener?.onInvalidate() }
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(redrawOwner)
        super.onDetachedFromWindow()
        scope.coroutineContext.cancelChildren()
        watchJob = null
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
            // As the library's own backdrops: what is behind does not swell or move with the
            // button, the glass shows what is under it where the press took it
            var sx = 1f
            var sy = 1f
            var dx = 0f
            var dy = 0f
            if (layerBlock != null && buttonWidth > 0 && buttonHeight > 0) {
                val w = buttonWidth.toFloat()
                val h = buttonHeight.toFloat()
                motion.update(w, h, density.density, highlight.pressProgress, highlight.offset)
                sx = motion.scaleX
                sy = motion.scaleY
                // Where its top-left corner went: scaled about its middle, then moved
                dx = w / 2f * (1f - sx) + motion.translationX
                dy = h / 2f * (1f - sy) + motion.translationY
            }
            scale(1f / sx, 1f / sy, Offset.Zero) {
                translate(-dx, -dy) {
                    drawIntoCanvas { source.draw(it.nativeCanvas) }
                }
            }
        }
    }

    @Composable
    override fun Content() {
        // This GONE host is drawn manually into another View's display list. A
        // successful (re)composition can change its glass after that owner's
        // last draw, without invalidating the owner itself. Request a new
        // frame after Compose applies the material, including for pooled buttons.
        androidx.compose.runtime.LaunchedEffect(sourceState, themeDarkState, tintState, surfaceColorState, cornerRadiusState) {
            removeCallbacks(redrawOwner)
            postOnAnimation(redrawOwner)
        }
        val density = LocalDensity.current
        // Read as the button is drawn: the owner draws it right after setting them
        GlasmioViewButton(
            backdrop = backdrop,
            isDark = themeDarkState,
            hasBackdrop = { sourceState != null },
            press = highlight,
            modifier = Modifier
                .fillMaxSize()
                .padding(with(density) { overflow.toDp() }),
            tint = { if (tintState != 0) Color(tintState) else Color.Unspecified },
            surfaceColor = { if (surfaceColorState != 0) Color(surfaceColorState) else Color.Unspecified },
            cornerRadius = {
                val radius = cornerRadiusState
                if (radius.isInfinite()) Dp.Infinity else with(density) { radius.toDp() }
            }
        )
    }

    /** Back at rest, without an owner: no source, no colors, no press. */
    private fun resetForPool() {
        removeCallbacks(redrawOwner)
        setSource(null)
        invalidateListener = null
        tintState = 0
        surfaceColorState = 0
        cornerRadiusState = Float.POSITIVE_INFINITY
        highlight.reset()
    }

    companion object {
        /** Room around the button for its swell, the lean towards the finger and Glasmio's shadow. */
        const val OVERFLOW_DP = 32

        /*
         * Buttons kept, out of sight, in the root of their window for the next owner there. A new button
         * goes into the window's root (a layout of the whole window), composes, and its glass compiles its
         * shaders on its first draw (the library caches them per button): a chat opening made a dozen of
         * them, and threw them away as it closed. A button let go stays in the root, composed, its shaders
         * ready, and the next screen takes it.
         */
        private val maxPooled = if (Runtime.getRuntime().maxMemory() <= 256L * 1024 * 1024) 6 else 12
        private val pools = HashMap<View, ArrayList<LiquidButtonView>>()

        // Only idle buttons are retained here. WindowRootSlot defers removing
        // children so trimming cannot mutate the decor during a traversal.
        @JvmStatic
        fun trimIdleButtons() {
            for (list in pools.values) {
                for (button in list) button.detach()
                list.clear()
            }
        }

        /** A button already in [owner]'s window, composed and at rest; null when there is none to take. */
        @JvmStatic
        fun obtainPooled(owner: View): LiquidButtonView? {
            val list = pools[owner.rootView] ?: return null
            while (list.isNotEmpty()) {
                val button = list.removeAt(list.size - 1)
                if (button.parent === owner.rootView && button.isAttachedToWindow) {
                    return button
                }
            }
            return null
        }

        /** Lets [button] go: kept in its window for the next owner, or taken out of it. */
        @JvmStatic
        fun recycle(button: LiquidButtonView) {
            button.resetForPool()
            val root = button.parent as? View
            if (root == null || !button.isAttachedToWindow) {
                button.detach()
                return
            }
            var list = pools[root]
            if (list == null) {
                list = ArrayList()
                pools[root] = list
                // The window going away takes its buttons with it
                root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {}

                    override fun onViewDetachedFromWindow(v: View) {
                        v.removeOnAttachStateChangeListener(this)
                        pools.remove(v)
                    }
                })
            }
            if (list.size >= maxPooled || list.contains(button)) {
                if (!list.contains(button)) {
                    button.detach()
                }
                return
            }
            list.add(button)
        }

        /** The glass needs RenderEffect. */
        @JvmStatic
        fun isSupported(): Boolean = LiquidToggleView.isSupported()
    }
}
