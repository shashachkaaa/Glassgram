package org.telegram.liquidglass

import android.app.Activity
import android.graphics.RenderNode
import android.graphics.Rect as AndroidRect
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.GlasmioAlertSurface
import io.github.neoruaa.glasmio.ui.GlasmioAlertButton
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlin.math.roundToInt

/**
 * Render flat Telegram message actions using the same native alert surface and list rows as the currency picker.
 * The surrounding Telegram popup retains its reaction picker, preview and message callbacks.
 */
object GlasmioContextRows {
    @JvmStatic
    fun create(activity: Activity, title: String, cancel: String, labels: Array<String>, icons: Array<Drawable?>,
               enabled: BooleanArray, destructive: BooleanArray, dark: Boolean, accent: Int,
               onCancel: Runnable, callback: GlasmioStatisticsDialog.OnSelect): View? {
        val root = activity.window.decorView
        if (activity.isFinishing || activity.isDestroyed || labels.isEmpty() ||
            root.width <= 0 || root.height <= 0) return null
        val node = RenderNode("GlasmioMessageActionsBackdrop")
        node.setPosition(0, 0, root.width, root.height)
        try {
            val canvas = node.beginRecording()
            try { root.draw(canvas) } finally { node.endRecording() }
        } catch (_: RuntimeException) { return null }
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val backdrop = object : Backdrop {
            override val isCoordinatesDependent = true
            override fun DrawScope.drawBackdrop(density: Density, coordinates: LayoutCoordinates?,
                layerBlock: (GraphicsLayerScope.() -> Unit)?) {
                val point = coordinates?.takeIf { it.isAttached }?.localToScreen(Offset.Zero) ?: return
                if (!point.x.isFinite() || !point.y.isFinite()) return
                drawIntoCanvas {
                    val canvas = it.nativeCanvas
                    if (!canvas.isHardwareAccelerated) return@drawIntoCanvas
                    canvas.save()
                    canvas.translate(origin[0] - point.x, origin[1] - point.y)
                    canvas.drawRenderNode(node)
                    canvas.restore()
                }
            }
        }
        val density = activity.resources.displayMetrics.density
        val widthDp = minOf(300f, (root.width / density - 76f)).coerceAtLeast(160f)
        val heightDp = minOf(52f * labels.size + 156f, root.height / density * 0.68f)
        val width = (widthDp * density).roundToInt()
        val height = (heightDp * density).roundToInt()
        // The popup is measured before it is attached. Defer Compose creation until it has
        // a real window and lifecycle owner; this placeholder already has its final size.
        return FrameLayout(activity).apply {
            minimumWidth = width
            minimumHeight = height
            clipChildren = false
            clipToPadding = false
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) {
                    post {
                    if (!isAttachedToWindow || childCount != 0) return@post
                    val host = ComposeView(activity)
                    host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                    ComposeOwners.install(this@apply)
                    addView(host, FrameLayout.LayoutParams(width, height))
                    host.setContent {
                        GlasmioTheme(isDark = dark, colors = defaultGlassColors(dark, Color(accent)),
                            appearance = GlasmioAppearanceStore.appearance(activity)) {
                            GlasmioAlertSurface(title = title, backdrop = backdrop) {
                                Column(Modifier.fillMaxWidth()
                                    .heightIn(max = (heightDp - 156f).coerceAtLeast(52f).dp)
                                    .verticalScroll(rememberScrollState())) {
                                    labels.forEachIndexed { index, label ->
                                        val icon = icons.getOrNull(index)
                                        GlasmioListRow(title = label,
                                            enabled = enabled.getOrElse(index) { true },
                                            titleColor = if (destructive.getOrElse(index) { false })
                                                LocalGlassColors.current.destructive else Color.Unspecified,
                                            showTopSeparator = index != 0, showDisclosure = false,
                                            leading = icon?.let { drawable ->
                                                { Canvas(Modifier.size(24.dp)) {
                                                    drawIntoCanvas {
                                                        val bounds = AndroidRect(drawable.bounds)
                                                        try {
                                                            drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                                                            drawable.draw(it.nativeCanvas)
                                                        } finally { drawable.bounds = bounds }
                                                    }
                                                } }
                                            },
                                            onClick = { callback.select(index) })
                                    }
                                }
                                GlasmioAlertButton(text = cancel, onClick = { onCancel.run() },
                                    modifier = Modifier.fillMaxWidth(), role = GlasmioAlertButtonRole.Cancel)
                            }
                        }
                    }
                    }
                }
                override fun onViewDetachedFromWindow(view: View) {
                    // Compose disposes automatically on detach; do not mutate a detaching ViewGroup.
                }
            })
        }
    }
}
