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
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.viewinterop.AndroidView
import android.view.ViewGroup
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.GlasmioAlertSurface
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlin.math.roundToInt

/**
 * Render Telegram message actions using the same native alert surface and list rows as the currency picker.
 * The surrounding Telegram popup retains its reaction picker, preview and message callbacks.
 *
 * There is no Cancel button: as with any context menu, a tap outside closes it. Telegram's own
 * informational items (who reacted or read it, the author, the emoji packs) are not actions: they
 * are shown as they are, in their place ([order]), and keep their own clicks and submenu pages.
 *
 * @param order what goes where, top to bottom: an index into [labels] (an action row), or
 *   `-1 - i` for [extras]`[i]`
 * @param extraHeights the height of each of [extras], px
 */
object GlasmioContextRows {
    @JvmStatic
    fun create(activity: Activity, title: String, labels: Array<String>, subtitles: Array<String?>,
               icons: Array<Drawable?>, enabled: BooleanArray, destructive: BooleanArray,
               extras: Array<View>, extraHeights: IntArray, order: IntArray,
               dark: Boolean, accent: Int, callback: GlasmioStatisticsDialog.OnSelect): View? {
        val root = activity.window.decorView
        if (activity.isFinishing || activity.isDestroyed || order.isEmpty() ||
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
        // The alert's padding and title; then each row (taller with a subtitle) and each item shown as is
        val contentDp = order.sumOf { item ->
            (if (item >= 0) (if (subtitles.getOrNull(item).isNullOrEmpty()) 52f else 68f)
             else extraHeights[-1 - item] / density).toDouble()
        }.toFloat()
        val heightDp = minOf(contentDp + Chrome, root.height / density * 0.68f)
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
                                    .heightIn(max = (heightDp - Chrome).coerceAtLeast(52f).dp)
                                    .verticalScroll(rememberScrollState())) {
                                    order.forEachIndexed { position, item ->
                                        if (item < 0) {
                                            val extra = extras[-1 - item]
                                            AndroidView(factory = {
                                                (extra.parent as? ViewGroup)?.removeView(extra)
                                                extra
                                            }, modifier = Modifier.fillMaxWidth()
                                                .height((extraHeights[-1 - item] / density).dp))
                                            return@forEachIndexed
                                        }
                                        val index = item
                                        val label = labels[index]
                                        val icon = icons.getOrNull(index)
                                        GlasmioListRow(title = label,
                                            subtitle = subtitles.getOrNull(index)?.takeIf { it.isNotEmpty() },
                                            enabled = enabled.getOrElse(index) { true },
                                            titleColor = if (destructive.getOrElse(index) { false })
                                                LocalGlassColors.current.destructive else Color.Unspecified,
                                            showTopSeparator = position != 0, showDisclosure = false,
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

    /** The alert's padding (14dp each side) and its title block, dp. */
    private const val Chrome = 100f
}
