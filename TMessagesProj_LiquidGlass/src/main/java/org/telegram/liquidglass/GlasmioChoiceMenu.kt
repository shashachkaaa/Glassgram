package org.telegram.liquidglass

import android.app.Activity
import android.graphics.RenderNode
import android.graphics.Rect as AndroidRect
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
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
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenu
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem
import io.github.neoruaa.glasmio.glass.glasmioMenuAnchor
import io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState
import io.github.neoruaa.glasmio.ui.GlasmioMenuSeparator

/**
 * Native anchored Glasmio menu. Its actual anchor is a snapshot of the tapped Telegram row
 * at the original bounds, rather than a synthetic pivot on the destination popup.
 * Glasmio owns acquisition, the two-lobe morph, window synchronization and dismissal.
 */
object GlasmioChoiceMenu {
    class Entry(
        val title: String, val icon: Drawable?, val enabled: Boolean,
        val destructive: Boolean, val checked: Boolean?, val subtitle: String?,
        val separatorBefore: Boolean, val children: Array<Entry>?, val action: Runnable?
    )

    @Composable
    private fun iconContent(drawable: Drawable?): (@Composable () -> Unit)? =
        drawable?.let {
            { Canvas(Modifier.size(24.dp)) {
                drawIntoCanvas { canvas ->
                    val old = AndroidRect(it.bounds)
                    try {
                        it.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                        it.draw(canvas.nativeCanvas)
                    } finally { it.bounds = old }
                }
            } }
        }

    @Composable
    private fun cascadeEntry(entry: Entry, execute: (Runnable?) -> Unit): GlasmioCascadingMenuItem {
        val children = mutableListOf<GlasmioCascadingMenuItem>()
        entry.children?.forEach { children.add(cascadeEntry(it, execute)) }
        return GlasmioCascadingMenuItem(title = entry.title, systemName = null,
            destructive = entry.destructive, separatorBefore = entry.separatorBefore,
            children = children, enabled = entry.enabled, onClick = { execute(entry.action) },
            subtitle = entry.subtitle, icon = iconContent(entry.icon), checked = entry.checked)
    }

    class Session internal constructor() {
        internal var expanded by mutableStateOf(true)
        internal var mounted = false
        internal var disposal: (() -> Unit)? = null
        internal var finish: (() -> Unit)? = null

        fun close() {
            if (mounted) expanded = false else finish?.invoke()
        }

        /** Immediate cleanup for a detached/replaced Telegram menu. */
        fun dispose() { disposal?.invoke() }
    }

    @JvmStatic
    fun show(activity: Activity, anchor: View, labels: Array<String>, selected: Int,
             dark: Boolean, accent: Int, callback: GlasmioStatisticsDialog.OnSelect): Boolean =
        openRows(activity, anchor, labels, arrayOfNulls<Drawable>(labels.size),
            BooleanArray(labels.size) { true }, selected, dark, accent, null, callback) != null

    @JvmStatic
    fun openRows(activity: Activity, anchor: View, labels: Array<String>, icons: Array<Drawable?>,
                 enabled: BooleanArray, selected: Int, dark: Boolean, accent: Int,
                 onClosed: Runnable?, callback: GlasmioStatisticsDialog.OnSelect): Session? =
        openTree(activity, anchor, Array(labels.size) { i ->
            Entry(labels[i], icons.getOrNull(i), enabled.getOrElse(i) { true }, false,
                if (selected >= 0) i == selected else null, null, false, null,
                Runnable { callback.select(i) })
        }, dark, accent, onClosed, "Options", "Expanded", "Collapsed")

    @JvmStatic
    fun openTree(activity: Activity, anchor: View, entries: Array<Entry>,
                 dark: Boolean, accent: Int, onClosed: Runnable?,
                 title: String, expandedDescription: String, collapsedDescription: String): Session? {
        val root = activity.window.decorView as? FrameLayout ?: return null
        if (activity.isFinishing || activity.isDestroyed || !anchor.isAttachedToWindow ||
            anchor.width <= 0 || anchor.height <= 0 || entries.isEmpty() || root.width <= 0 || root.height <= 0) return null
        if (anchor.rootView !== root.rootView) return null

        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val location = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val x = location[0] - origin[0]
        val y = location[1] - origin[1]
        if (x < 0 || y < 0 || x + anchor.width > root.width || y + anchor.height > root.height) return null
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
        } catch (_: RuntimeException) { return null }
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
        val session = Session()
        val previousAlpha = anchor.alpha
        var finished = false
        var pendingAction: Runnable? = null
        fun dispose(notify: Boolean) {
            if (finished) return
            finished = true
            session.disposal = null
            session.finish = null
            anchor.alpha = previousAlpha
            root.post {
                root.removeView(host)
                if (notify && !activity.isFinishing && !activity.isDestroyed) {
                    onClosed?.run()
                    pendingAction?.run()
                }
            }
        }
        session.disposal = { dispose(false) }
        session.finish = { dispose(true) }
        host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        // The platform view is only a window/anchor host, not a second menu renderer.
        root.addView(host, FrameLayout.LayoutParams(w, h).apply {
            gravity = android.view.Gravity.TOP or android.view.Gravity.LEFT
            leftMargin = x
            topMargin = y
        })
        ComposeOwners.install(host)
        host.setContent {
            DisposableEffect(Unit) {
                session.mounted = true
                anchor.alpha = 0f
                onDispose {
                    session.mounted = false
                    anchor.alpha = previousAlpha
                }
            }
            GlasmioTheme(isDark = dark, colors = defaultGlassColors(dark, Color(accent)),
                appearance = GlasmioAppearanceStore.appearance(activity)) {
                if (entries.any { !it.children.isNullOrEmpty() }) {
                    val anchorState = rememberGlasmioMenuAnchorState()
                    Canvas(Modifier.fillMaxSize().glasmioMenuAnchor(anchorState)) {
                        drawIntoCanvas { if (it.nativeCanvas.isHardwareAccelerated) it.nativeCanvas.drawRenderNode(picture) }
                    }
                    val items = mutableListOf<GlasmioCascadingMenuItem>()
                    entries.forEach { entry ->
                        items.add(cascadeEntry(entry) { action ->
                            // The library calls its pending action immediately after onDismiss;
                            // dispose posts removal and the action to the original Android window.
                            pendingAction = action
                        })
                    }
                    GlasmioCascadingMenu(
                        anchorBounds = anchorState.bounds, menuAnchorState = anchorState,
                        items = items, title = title, expandedDescription = expandedDescription,
                        collapsedDescription = collapsedDescription, backdrop = backdrop,
                        useAccentIcons = false, hostVisible = session.expanded,
                        onDismiss = { dispose(true) },
                    )
                } else {
                    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.60f).dp
                    GlasmioMenu(
                        expanded = session.expanded,
                        onExpandedChange = { session.expanded = it },
                        itemCount = entries.size,
                        modifier = Modifier.fillMaxSize(), backdrop = backdrop,
                        morphFromAnchor = true, alignToAnchorStart = false,
                        menuWidth = 240.dp,
                        heightOverride = minOf(maxHeight, (entries.size * 44 + 20 +
                            entries.count { it.separatorBefore } * 12).dp),
                        onClosed = { dispose(true) },
                        anchor = {
                            Canvas(Modifier.fillMaxSize()) {
                                drawIntoCanvas {
                                    if (it.nativeCanvas.isHardwareAccelerated) it.nativeCanvas.drawRenderNode(picture)
                                }
                            }
                        }
                    ) { childBackdrop, close ->
                        Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())) {
                            entries.forEach { entry ->
                                if (entry.separatorBefore) GlasmioMenuSeparator()
                                GlasmioMenuItem(title = entry.title, checked = entry.checked,
                                    backdrop = childBackdrop, enabled = entry.enabled,
                                    destructive = entry.destructive, subtitle = entry.subtitle,
                                    icon = iconContent(entry.icon),
                                    onClick = { pendingAction = entry.action; close() })
                            }
                        }
                    }
                }
            }
        }
        return session
    }
}
