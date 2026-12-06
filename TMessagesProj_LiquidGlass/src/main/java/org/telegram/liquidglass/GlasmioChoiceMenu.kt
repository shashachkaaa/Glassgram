package org.telegram.liquidglass

import android.app.Activity
import androidx.compose.runtime.CompositionLocalProvider
import io.github.neoruaa.glasmio.ui.LocalGlasmioMenuPopupFocusable
import android.graphics.RenderNode
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.view.ViewTreeObserver
import kotlin.math.roundToInt
import android.graphics.Rect as AndroidRect
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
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

/**
 * Native anchored Glasmio menu. Its actual anchor is a snapshot of the tapped Telegram row
 * at the original bounds, rather than a synthetic pivot on the destination popup.
 * Glasmio owns acquisition, the two-lobe morph, window synchronization and dismissal.
 */
object GlasmioChoiceMenu {
    /** Menus opened over the keyboard: their popup leaves the window its focus, so Back reaches the activity. */
    private val passiveSessions = ArrayList<Session>()

    /** Closes the last menu opened over the keyboard; for the activity's Back. */
    @JvmStatic
    fun closeForBack(invoked: Boolean): Boolean {
        val session = passiveSessions.lastOrNull() ?: return false
        if (invoked) session.close()
        return true
    }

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
                        val iw = it.intrinsicWidth.takeIf { value -> value > 0 } ?: size.width.roundToInt()
                        val ih = it.intrinsicHeight.takeIf { value -> value > 0 } ?: size.height.roundToInt()
                        val scale = minOf(size.width / iw, size.height / ih)
                        val w = (iw * scale).roundToInt().coerceAtLeast(1)
                        val h = (ih * scale).roundToInt().coerceAtLeast(1)
                        val x = ((size.width - w) / 2f).roundToInt()
                        val y = ((size.height - h) / 2f).roundToInt()
                        it.setBounds(x, y, x + w, y + h)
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

    /** A hardware bitmap cannot be drawn on a software canvas: there it is left out. */
    private fun drawPicture(canvas: android.graphics.Canvas, picture: Bitmap, paint: Paint, w: Int, h: Int) {
        if (picture.config == Bitmap.Config.HARDWARE && !canvas.isHardwareAccelerated) return
        // only the anchor's own corner of a renderer kept from a larger one
        val area = AndroidRect(0, 0, minOf(w, picture.width), minOf(h, picture.height))
        canvas.drawBitmap(picture, area, area, paint)
    }

    /**
     * The anchor's pixels as the screen shows them. Its glass (LiquidButtonView) is drawn by HWUI only:
     * a software canvas got the old tinted fallback with the press glow instead, and that light spot
     * was what the menu collapsed into until the real button came back. Rendered offscreen on the
     * process's RenderThread into independent pixels, which survive hiding the anchor.
     */
    private class AnchorCapture(private val w: Int, private val h: Int) {
        private val node = RenderNode("GlasmioChoiceAnchor").apply { setPosition(0, 0, w, h) }
        private var target: Target? = null
        /** The image the last picture wraps: kept open, so the renderer does not draw over its buffer. */
        private var held: android.media.Image? = null
        private var failed = false

        /**
         * The offscreen renderer and its surface. Making one (and destroying it) cost more than the
         * capture itself, each time a menu opened: the last one is kept for the next menu.
         */
        private class Target(val w: Int, val h: Int) {
            val reader: ImageReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
            val renderer = HardwareRenderer().also {
                it.isOpaque = false
                it.setSurface(reader.surface)
            }

            fun destroy() {
                renderer.destroy()
                reader.close()
            }
        }

        companion object {
            private var spare: Target? = null

            /**
             * The kept renderer when it is large enough: the anchor is drawn at its top-left corner,
             * the rest of the picture stays transparent. Not one four times as large, for the memory.
             */
            private fun obtain(w: Int, h: Int): Target {
                val t = spare
                if (t != null && t.w >= w && t.h >= h && t.w.toLong() * t.h <= 4L * w * h) {
                    spare = null
                    return t
                }
                return Target(w, h)
            }

            /** Keeps the larger of the two: it serves the most anchors. */
            private fun recycle(t: Target) {
                val old = spare
                if (old == null || old === t) {
                    spare = t
                } else if (t.w.toLong() * t.h >= old.w.toLong() * old.h) {
                    spare = t
                    old.destroy()
                } else {
                    t.destroy()
                }
            }
        }

        /**
         * The picture as a hardware bitmap over the image's buffer: no copy to the CPU, which waited
         * for the GPU and read the pixels back. Drawn only on a hardware canvas.
         */
        fun capture(draw: (android.graphics.Canvas) -> Unit): Bitmap? {
            if (failed) return null
            return try {
                val canvas = node.beginRecording(w, h)
                try { draw(canvas) } finally { node.endRecording() }
                val t = target ?: obtain(w, h).also {
                    it.renderer.setContentRoot(node)
                    target = it
                }
                t.renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
                val image = t.reader.acquireLatestImage() ?: return null
                val buffer = image.hardwareBuffer
                val bitmap = try {
                    buffer?.let { Bitmap.wrapHardwareBuffer(it, ColorSpace.get(ColorSpace.Named.SRGB)) }
                } finally { buffer?.close() }
                if (bitmap == null) {
                    image.close()
                    return null
                }
                held?.close()
                held = image
                bitmap
            } catch (_: Throwable) {
                failed = true
                destroy()
                null
            }
        }

        fun destroy() {
            held?.close()
            held = null
            target?.let {
                target = null
                if (failed) it.destroy() else recycle(it)
            }
            node.discardDisplayList()
        }
    }

    class Session internal constructor() {
        internal var expanded by mutableStateOf(true)
        internal var mounted = false
        internal var rows by mutableStateOf(emptyList<Entry>())
        fun replaceEntries(entries: Array<Entry>) { rows = entries.toList() }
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
                 title: String, expandedDescription: String, collapsedDescription: String): Session? =
        openInternal(activity, anchor, entries, dark, accent, onClosed, title, expandedDescription,
            collapsedDescription, null, false, null, null)

    /**
     * Like [openTree] for a button whose glass its header draws, outside the button's View: [glass] is
     * that glass in the button's coordinates. The menu shrinks back into a picture of the button as it
     * is on screen, its glass with it, instead of the bare icon until the live button returns.
     */
    @JvmStatic
    fun openTreeOnGlass(activity: Activity, anchor: View, entries: Array<Entry>,
                 dark: Boolean, accent: Int, onClosed: Runnable?,
                 title: String, expandedDescription: String, collapsedDescription: String,
                 visibility: AnchorVisibility?, glass: android.graphics.RectF): Session? {
        // The glass is wider than the button's View (a 46dp circle around a narrower item):
        // the picture and the morph's source are the whole glass, not cut to the View's sides
        val bounds = AndroidRect(0, 0, anchor.width, anchor.height)
        val outer = AndroidRect()
        glass.roundOut(outer)
        bounds.union(outer)
        // ...within the window, which a glass at the screen's edge may pass
        val at = IntArray(2).also { anchor.getLocationInWindow(it) }
        val root = anchor.rootView
        bounds.intersect(-at[0], -at[1], root.width - at[0], root.height - at[1])
        return openInternal(activity, anchor, entries, dark, accent, onClosed, title, expandedDescription,
            collapsedDescription, bounds, false, visibility, null, glass = glass)
    }

    /** Dialogs and full-screen sheets have a separate Android window. Host the
     * anchor and its backdrop in that window instead of behind it in the activity. */
    @JvmStatic
    fun openTreeInAnchorWindow(activity: Activity, anchor: View, entries: Array<Entry>,
                 dark: Boolean, accent: Int, onClosed: Runnable?,
                 title: String, expandedDescription: String, collapsedDescription: String): Session? =
        openInternal(activity, anchor, entries, dark, accent, onClosed, title, expandedDescription,
            collapsedDescription, null, false, null, null, useAnchorWindow = true)

    fun interface AnchorVisibility { fun setHidden(hidden: Boolean) }

    @JvmStatic
    fun openTreeWithVisibility(activity: Activity, anchor: View, entries: Array<Entry>,
                 dark: Boolean, accent: Int, onClosed: Runnable?,
                 title: String, expandedDescription: String, collapsedDescription: String,
                 visibility: AnchorVisibility): Session? =
        openInternal(activity, anchor, entries, dark, accent, onClosed, title, expandedDescription,
            collapsedDescription, null, false, visibility, null)
    fun interface AnchorArtwork { fun draw(canvas: android.graphics.Canvas, width: Int, height: Int) }

    @JvmStatic
    fun openCropped(activity: Activity, anchor: View, bounds: AndroidRect, entries: Array<Entry>,
                    dark: Boolean, accent: Int, onClosed: Runnable?, title: String,
                    expandedDescription: String, collapsedDescription: String,
                    visibility: AnchorVisibility): Session? =
        openInternal(activity, anchor, entries, dark, accent, onClosed, title, expandedDescription,
            collapsedDescription, bounds, false, visibility, null)

    /**
     * Like [openCropped], for a button whose circle its view leaves out while the menu has it: [artwork]
     * draws the view with that circle anyway, and the picture the menu collapses into is taken again
     * as the button changes under it (its press springing back), as for an anchor hidden by its alpha.
     */
    @JvmStatic
    fun openCroppedLive(activity: Activity, anchor: View, bounds: AndroidRect, entries: Array<Entry>,
                        dark: Boolean, accent: Int, onClosed: Runnable?, title: String,
                        expandedDescription: String, collapsedDescription: String,
                        visibility: AnchorVisibility, artwork: AnchorArtwork): Session? =
        openInternal(activity, anchor, entries, dark, accent, onClosed, title, expandedDescription,
            collapsedDescription, bounds, false, visibility, null, artwork, retakeArtwork = true)

    internal fun openTab(activity: Activity, anchor: View, bounds: AndroidRect, entries: Array<Entry>,
                         dark: Boolean, accent: Int, onClosed: Runnable?, title: String,
                         expandedDescription: String, collapsedDescription: String,
                         visibility: AnchorVisibility, artwork: AnchorArtwork): Session? =
        openInternal(activity, anchor, entries, dark, accent, onClosed, title, expandedDescription,
            collapsedDescription, bounds, false, visibility, null, artwork)

    @JvmStatic
    fun openProfile(activity: Activity, anchor: View, bounds: AndroidRect, entries: Array<Entry>,
                    dark: Boolean, accent: Int, onClosed: Runnable?, title: String,
                    expandedDescription: String, collapsedDescription: String,
                    visibility: AnchorVisibility, onNearEnd: Runnable): Session? =
        openInternal(activity, anchor, entries, dark, accent, onClosed, title, expandedDescription,
            collapsedDescription, bounds, true, visibility, onNearEnd)

    private fun openInternal(activity: Activity, anchor: View, entries: Array<Entry>,
                 dark: Boolean, accent: Int, onClosed: Runnable?,
                 title: String, expandedDescription: String, collapsedDescription: String,
                 localBounds: AndroidRect?, forceCascade: Boolean, visibility: AnchorVisibility?, onNearEnd: Runnable?,
                 artwork: AnchorArtwork? = null, useAnchorWindow: Boolean = false,
                 glass: android.graphics.RectF? = null, retakeArtwork: Boolean = false): Session? {
        val root = (if (useAnchorWindow) anchor.rootView else activity.window.decorView) as? FrameLayout ?: return null
        if (activity.isFinishing || activity.isDestroyed || !anchor.isAttachedToWindow ||
            anchor.width <= 0 || anchor.height <= 0 || entries.isEmpty() || root.width <= 0 || root.height <= 0) return null
        if (anchor.rootView !== root.rootView) return null

        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val location = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val bounds = localBounds ?: AndroidRect(0, 0, anchor.width, anchor.height)
        val x = location[0] - origin[0] + bounds.left
        val y = location[1] - origin[1] + bounds.top
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0 || x < 0 || y < 0 || x + w > root.width || y + h > root.height) return null
        // The menu takes over from the tap: the anchor comes back at rest, not with the
        // tap's ripple or press still on it (it is out of sight until then anyway).
        anchor.isPressed = false
        anchor.jumpDrawablesToCurrentState()
        val source = RenderNode("GlasmioChoiceBackdrop")
        source.setPosition(0, 0, root.width, root.height)
        val drawAnchor: (android.graphics.Canvas) -> Unit = { canvas ->
            if (artwork != null) artwork.draw(canvas, w, h)
            else if (glass != null && canvas.isHardwareAccelerated) {
                // The window as it is there, inside the glass: the header's glass and the icon on it
                val radius = minOf(glass.width(), glass.height()) / 2f
                val clip = android.graphics.Path().apply {
                    addRoundRect(glass.left - bounds.left, glass.top - bounds.top,
                        glass.right - bounds.left, glass.bottom - bounds.top, radius, radius,
                        android.graphics.Path.Direction.CW)
                }
                canvas.save()
                canvas.clipPath(clip)
                canvas.translate(-x.toFloat(), -y.toFloat())
                canvas.drawRenderNode(source)
                canvas.restore()
            } else {
                canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                anchor.draw(canvas)
            }
        }
        // Independent source pixels: the native preview must survive hiding the
        // Android anchor, including when its child display lists are invalidated.
        val capture = AnchorCapture(w, h)
        val picturePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val initialPicture: Bitmap
        try {
            val bg = source.beginRecording()
            try { root.draw(bg) } finally { source.endRecording() }
            initialPicture = capture.capture(drawAnchor) ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                // No offscreen renderer: the old software picture, without the glass's lens
                drawAnchor(android.graphics.Canvas(it))
            }
        } catch (_: RuntimeException) {
            capture.destroy()
            return null
        }
        initialPicture.density = Bitmap.DENSITY_NONE
        // What the collapsing menu ends in: taken again while the hidden anchor still changes
        // (its press springing back), so the menu lands on the button as it is now. Only an anchor
        // hidden by its alpha, which View.draw leaves out: one hidden through a callback
        // (a header pill, a profile button, a tab) then draws nothing, and the menu collapsed
        // into an empty spot.
        var picture by mutableStateOf(initialPicture)
        // A picture of the window is taken once: the anchor is hidden in it from then on
        val retakePicture = visibility == null && artwork == null && glass == null || retakeArtwork && artwork != null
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
        // Taking the window's focus would hide the keyboard for as long as the menu is open
        // (the field gets it back on closing): over the keyboard the popup does not take it.
        val keepFocus = root.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true
        if (keepFocus) passiveSessions.add(session)
        session.replaceEntries(entries)
        val cascade = forceCascade || entries.any { !it.children.isNullOrEmpty() || it.separatorBefore || it.subtitle != null }
        val previousAlpha = anchor.alpha
        fun hideAnchor(hidden: Boolean) {
            if (visibility != null) visibility.setHidden(hidden)
            else anchor.alpha = if (hidden) 0f else previousAlpha
            anchor.invalidate()
        }
        // The real View must return in the source-window frame that Glasmio
        // synchronizes with the popup disappearing, not in the later onClosed.
        val handoff: (Boolean) -> Unit = { hidden ->
            hideAnchor(hidden)
            host.alpha = if (hidden) 1f else 0f
            host.invalidate()
            root.invalidate()
        }
        var finished = false
        var pendingAction: Runnable? = null
        var recaptureQueued = false
        val recapture = Runnable {
            recaptureQueued = false
            if (!finished && anchor.isAttachedToWindow) {
                capture.capture(drawAnchor)?.let {
                    it.density = Bitmap.DENSITY_NONE
                    picture = it
                }
            }
        }
        val observer = root.viewTreeObserver
        val anchorChanges = ViewTreeObserver.OnPreDrawListener {
            if (!finished && !recaptureQueued && anchor.isDirty) {
                recaptureQueued = true
                root.postDelayed(recapture, 32)
            }
            true
        }
        if (retakePicture) observer.addOnPreDrawListener(anchorChanges)
        fun dispose(notify: Boolean) {
            if (finished) return
            finished = true
            passiveSessions.remove(session)
            session.disposal = null
            session.finish = null
            root.removeCallbacks(recapture)
            if (observer.isAlive) observer.removeOnPreDrawListener(anchorChanges)
            else if (root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnPreDrawListener(anchorChanges)
            handoff(false)
            root.post {
                capture.destroy()
                root.removeView(host)
                if (notify && root.isAttachedToWindow && !activity.isFinishing && !activity.isDestroyed) {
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
                onDispose {
                    session.mounted = false
                    handoff(false)
                }
            }
            CompositionLocalProvider(LocalGlasmioMenuPopupFocusable provides !keepFocus) {
            GlasmioTheme(isDark = dark, colors = defaultGlassColors(dark, Color(accent)),
                appearance = GlasmioAppearanceStore.appearance(activity)) {
                val currentEntries = session.rows
                if (cascade) {
                    val anchorState = rememberGlasmioMenuAnchorState()
                    Canvas(Modifier.fillMaxSize().glasmioMenuAnchor(anchorState)) {
                        drawIntoCanvas { drawPicture(it.nativeCanvas, picture, picturePaint, w, h) }
                    }
                    val items = mutableListOf<GlasmioCascadingMenuItem>()
                    currentEntries.forEach { entry ->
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
                        forceBelowAnchor = forceCascade,
                        onNearEnd = onNearEnd?.let { callback -> { callback.run() } },
                        onHostAnchorHidden = handoff,
                        onDismiss = { dispose(true) },
                    )
                } else {
                    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.60f).dp
                    val density = LocalDensity.current
                    val textMeasurer = rememberTextMeasurer()
                    val longestTitle = currentEntries.maxOfOrNull { entry ->
                        textMeasurer.measure(entry.title, style = TextStyle(fontSize = 17.sp),
                            maxLines = if ('\n' in entry.title) 2 else 1).size.width
                    } ?: 0
                    val windowWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
                    val width = maxOf(240.dp, with(density) { longestTitle.toDp() } + 104.dp)
                        .coerceAtMost((windowWidth - 24.dp).coerceAtLeast(1.dp))
                    GlasmioMenu(
                        expanded = session.expanded,
                        onExpandedChange = { session.expanded = it },
                        itemCount = currentEntries.size,
                        modifier = Modifier.fillMaxSize(), backdrop = backdrop,
                        morphFromAnchor = true, alignToAnchorStart = false, anchorEnabled = false,
                        onHostAnchorHidden = handoff,
                        menuWidth = width,
                        heightOverride = minOf(maxHeight, (20 + currentEntries.sumOf { entry ->
                            44 + (if ('\n' in entry.title) 20 else 0) + (if (entry.subtitle != null) 12 else 0)
                        }).dp),
                        onClosed = { dispose(true) },
                        anchor = {
                            Canvas(Modifier.fillMaxSize()) {
                                drawIntoCanvas { drawPicture(it.nativeCanvas, picture, picturePaint, w, h) }
                            }
                        }
                    ) { childBackdrop, close ->
                        Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())) {
                            currentEntries.forEach { entry ->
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
        }
        return session
    }
}
