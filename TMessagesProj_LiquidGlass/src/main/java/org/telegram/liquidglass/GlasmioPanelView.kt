package org.telegram.liquidglass

import android.content.Context
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.neoruaa.glasmio.glass.navigationGlassBackground
import io.github.neoruaa.glasmio.glass.rememberNavigationInnerShadows
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.render.Backdrop

/** Hosts the real Glasmio material in Telegram's existing Drawable window background. */
class GlasmioPanelView(context: Context) : AbstractComposeView(context) {
    private val slot = WindowRootSlot(this)
    private var owner: View? = null
    private var invalidateOwner: Runnable? = null
    private var source: GlassLayer.Backdrop? = null
    private var top by mutableFloatStateOf(0f)
    private var bottom by mutableFloatStateOf(0f)
    private var dark by mutableStateOf(false)
    private var sheetState by mutableStateOf(false)
    private var version by mutableIntStateOf(0)
    private var attachPending = false

    init {
        visibility = View.GONE
        clipChildren = false
        clipToPadding = false
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
    }

    private val listener = object : OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { scheduleAttach(v) }
        override fun onViewDetachedFromWindow(v: View) {
            v.removeOnAttachStateChangeListener(this)
            if (owner === v) {
                owner = null
                invalidateOwner = null
                source = null
                slot.detach()
            }
        }
    }

    /**
     * A sheet's background rather than a menu's: Glasmio's sheet material, as its sheet surface
     * has it (RegularLarge under its own container coat), in continuous corners.
     */
    fun setSheet(value: Boolean) {
        sheetState = value
    }

    fun bind(host: View, invalidation: Runnable) {
        if (owner !== host) {
            owner?.removeOnAttachStateChangeListener(listener)
            owner = host
            host.addOnAttachStateChangeListener(listener)
        }
        invalidateOwner = invalidation
        if (!isAttachedToWindow) scheduleAttach(host)
    }

    private fun scheduleAttach(host: View) {
        if (attachPending) return
        attachPending = true
        host.post {
            attachPending = false
            if (owner === host && host.isAttachedToWindow) {
                slot.attach(host)
                invalidateOwner?.run()
            }
        }
    }

    override fun onAttachedToWindow() {
        ComposeOwners.install(this)
        super.onAttachedToWindow()
    }

    fun drawInto(canvas: Canvas, width: Int, height: Int, topRadius: Float,
                 bottomRadius: Float, darkTheme: Boolean, backdrop: GlassLayer.Backdrop): Boolean {
        if (!isAttachedToWindow || !canvas.isHardwareAccelerated || width <= 0 || height <= 0) return false
        val max = minOf(width, height) * 0.5f
        top = topRadius.coerceIn(0f, max)
        bottom = bottomRadius.coerceIn(0f, max)
        dark = darkTheme
        source = backdrop
        version++
        Snapshot.sendApplyNotifications()
        if (measuredWidth != width || measuredHeight != height || isLayoutRequested || childCount == 0) {
            measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            layout(0, 0, width, height)
        }
        if (childCount == 0) return false
        draw(canvas)
        return true
    }

    private val raw = object : Backdrop {
        override val isCoordinatesDependent: Boolean = true
        override fun DrawScope.drawBackdrop(density: Density, coordinates: LayoutCoordinates?,
            layerBlock: (GraphicsLayerScope.() -> Unit)?) {
            version
            drawIntoCanvas { source?.draw(it.nativeCanvas) }
        }
    }

    @Composable
    override fun Content() {
        val isDark = dark
        val isSheet = sheetState
        GlasmioTheme(isDark = isDark, appearance = GlasmioAppearanceStore.appearance(context)) {
        val inner = rememberNavigationInnerShadows(true)
        val density = LocalDensity.current
        val shape: androidx.compose.ui.graphics.Shape = with(density) {
            if (isSheet) com.kyant.capsule.ContinuousRoundedRectangle(
                topStart = top.toDp(), topEnd = top.toDp(), bottomStart = bottom.toDp(), bottomEnd = bottom.toDp())
            else AbsoluteRoundedCornerShape(top.toDp(), top.toDp(), bottom.toDp(), bottom.toDp())
        }
        Box(Modifier.fillMaxSize().clip(shape).navigationGlassBackground(
            backdrop = raw,
            shape = { shape },
            containerColor = if (isSheet) io.github.neoruaa.glasmio.core.LocalGlassColors.current.container
                else if (isDark) Color(0xFF202020) else Color.White,
            navigationMaterial = true,
            innerShadows = inner,
            isDark = isDark,
            material = if (isSheet) NavigationGlassMaterial.RegularLarge else NavigationGlassMaterial.RegularMedium,
            shadowAlpha = 0f,
        ))
        }
    }
}
