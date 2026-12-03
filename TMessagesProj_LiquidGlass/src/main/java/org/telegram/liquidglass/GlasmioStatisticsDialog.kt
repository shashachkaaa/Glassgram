package org.telegram.liquidglass

import android.app.Activity
import android.graphics.RenderNode
import android.view.ViewGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import kotlinx.coroutines.delay

/** Native Glasmio dialog, with the existing statistics data and selection callbacks. */
object GlasmioStatisticsDialog {
    fun interface OnSelect { fun select(index: Int) }

    @JvmStatic
    fun show(activity: Activity, title: String, items: Array<out CharSequence>,
             close: String, dark: Boolean, accent: Int, onSelect: OnSelect?) {
        val root = activity.window.decorView as? ViewGroup ?: return
        if (activity.isFinishing || activity.isDestroyed || root.width <= 0 || root.height <= 0) return
        // Capture the underlying window before adding the composition which owns the dialog.
        val recording = RenderNode("GlasmioStatisticsSource")
        recording.setPosition(0, 0, root.width, root.height)
        val canvas = recording.beginRecording()
        try { root.draw(canvas) } finally { recording.endRecording() }
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val backdrop = object : Backdrop {
            override val isCoordinatesDependent = true
            override fun DrawScope.drawBackdrop(density: Density, coordinates: LayoutCoordinates?,
                layerBlock: (GraphicsLayerScope.() -> Unit)?) {
                val point = coordinates?.takeIf { it.isAttached }?.localToScreen(Offset.Zero) ?: return
                if (!point.x.isFinite() || !point.y.isFinite()) return
                drawIntoCanvas {
                    val c = it.nativeCanvas
                    if (!c.isHardwareAccelerated) return@drawIntoCanvas
                    c.save()
                    c.translate(origin[0] - point.x, origin[1] - point.y)
                    c.drawRenderNode(recording)
                    c.restore()
                }
            }
        }
        val host = ComposeView(activity)
        ComposeOwners.install(host)
        host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        host.setContent {
            var visible by remember { mutableStateOf(true) }
            var selected by remember { mutableIntStateOf(-1) }
            LaunchedEffect(visible) {
                if (!visible) {
                    delay(450)
                    root.post {
                        root.removeView(host)
                        if (selected >= 0 && !activity.isFinishing) onSelect?.select(selected)
                    }
                }
            }
            GlasmioTheme(isDark = dark, colors = defaultGlassColors(dark, Color(accent)), appearance = GlasmioAppearanceStore.appearance(LocalContext.current)) {
                GlasmioAlertDialog(
                    title = title,
                    onDismissRequest = { visible = false },
                    visible = visible,
                    backdrop = backdrop,
                    buttons = listOf(GlasmioAlertButtonSpec(close, { visible = false }, GlasmioAlertButtonRole.Cancel)),
                ) {
                    Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        items.forEachIndexed { index, item ->
                            GlasmioListRow(
                                title = item.toString(),
                                showTopSeparator = index != 0,
                                showDisclosure = onSelect != null,
                                onClick = if (onSelect == null) null else ({
                                    selected = index
                                    visible = false
                                }),
                            )
                        }
                    }
                }
            }
        }
        root.addView(host, ViewGroup.LayoutParams(1, 1))
    }
}
