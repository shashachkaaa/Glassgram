package org.telegram.liquidglass

import android.app.Activity
import android.graphics.RenderNode
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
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
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem

/**
 * Native anchored Glasmio menu. Its actual anchor is a snapshot of the tapped Telegram row
 * at the original bounds, rather than a synthetic pivot on the destination popup.
 * Glasmio owns acquisition, the two-lobe morph, window synchronization and dismissal.
 */
object GlasmioChoiceMenu {
    @JvmStatic
    fun show(activity: Activity, anchor: View, labels: Array<String>, selected: Int,
             dark: Boolean, accent: Int, callback: GlasmioStatisticsDialog.OnSelect): Boolean {
        val root = activity.window.decorView as? FrameLayout ?: return false
        if (activity.isFinishing || activity.isDestroyed || !anchor.isAttachedToWindow ||
            anchor.width <= 0 || anchor.height <= 0 || labels.isEmpty() || root.width <= 0 || root.height <= 0) return false
        if (anchor.rootView !== root.rootView) return false

        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val location = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val x = location[0] - origin[0]
        val y = location[1] - origin[1]
        if (x < 0 || y < 0 || x + anchor.width > root.width || y + anchor.height > root.height) return false
        val w = anchor.width
        val h = anchor.height
        val source = RenderNode("GlasmioChoiceBackdrop")
        source.setPosition(0, 0, root.width, root.height)
        val picture = RenderNode("GlasmioChoiceAnchor")
        picture.setPosition(0, 0, w, h)
        try {
            val bg = source.beginRecording()
            try { root.draw(bg) } finally { source.endRecording() }
            val fg = picture.beginRecording()
            try { anchor.draw(fg) } finally { picture.endRecording() }
        } catch (_: RuntimeException) { return false }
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
                    canvas.drawRenderNode(source)
                    canvas.restore()
                }
            }
        }
        val host = ComposeView(activity)
        host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        // The platform view is only a window/anchor host, not a second menu renderer.
        root.addView(host, FrameLayout.LayoutParams(w, h).apply {
            gravity = android.view.Gravity.TOP or android.view.Gravity.LEFT
            leftMargin = x
            topMargin = y
        })
        ComposeOwners.install(host)
        host.setContent {
            var expanded by remember { mutableStateOf(true) }
            var choice by remember { mutableIntStateOf(-1) }
            val previousAlpha = remember { anchor.alpha }
            DisposableEffect(Unit) {
                anchor.alpha = 0f
                onDispose { anchor.alpha = previousAlpha }
            }
            GlasmioTheme(isDark = dark, colors = defaultGlassColors(dark, Color(accent)),
                appearance = GlasmioAppearanceStore.appearance(activity)) {
                GlasmioMenu(
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                    itemCount = labels.size,
                    modifier = Modifier.fillMaxSize(),
                    backdrop = backdrop,
                    morphFromAnchor = true,
                    alignToAnchorStart = false,
                    menuWidth = 240.dp,
                    onClosed = {
                        val index = choice
                        root.post {
                            anchor.alpha = previousAlpha
                            root.removeView(host)
                            if (index >= 0 && !activity.isFinishing && !activity.isDestroyed) callback.select(index)
                        }
                    },
                    anchor = {
                        Canvas(Modifier.fillMaxSize()) {
                            drawIntoCanvas {
                                val canvas = it.nativeCanvas
                                if (canvas.isHardwareAccelerated) canvas.drawRenderNode(picture)
                            }
                        }
                    }
                ) { childBackdrop, close ->
                    labels.forEachIndexed { index, label ->
                        GlasmioMenuItem(title = label, checked = index == selected,
                            backdrop = childBackdrop, onClick = {
                                choice = index
                                close()
                            })
                    }
                }
            }
        }
        return true
    }
}
