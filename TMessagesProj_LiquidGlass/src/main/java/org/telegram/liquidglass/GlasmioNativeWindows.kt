package org.telegram.liquidglass

import android.app.Activity
import android.graphics.RenderNode
import android.view.ViewGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.*
import io.github.neoruaa.glasmio.icons.SfIcon
import kotlinx.coroutines.delay

/**
 * Mount a Glasmio modal in the activity composition. No Android Dialog or Drawable supplies
 * its layout/animation: those belong to Glasmio. Only the underlying Telegram content is captured.
 */
internal object GlasmioModalHost {
    fun show(activity: Activity, dark: Boolean, accent: Int, exitMs: Long = 650,
             content: @Composable (Backdrop, Boolean, (() -> Unit) -> Unit) -> Unit): Boolean =
        open(activity, dark, accent, exitMs, null, content) != null

    /**
     * As [show], and the returned [Runnable] closes the modal from outside, as a tap outside it
     * does; null when it could not be shown. [onClosed] runs once it is gone, after the action
     * it was closed with, however it was closed.
     */
    fun open(activity: Activity, dark: Boolean, accent: Int, exitMs: Long, onClosed: Runnable?,
             content: @Composable (Backdrop, Boolean, (() -> Unit) -> Unit) -> Unit): Runnable? {
        val root = activity.window.decorView as? ViewGroup ?: return null
        if (activity.isFinishing || activity.isDestroyed || root.width <= 0 || root.height <= 0) return null
        val node = RenderNode("GlasmioModalSource")
        node.setPosition(0, 0, root.width, root.height)
        try {
            val canvas = node.beginRecording()
            try { root.draw(canvas) } finally { node.endRecording() }
        } catch (_: RuntimeException) { return null }
        val origin = IntArray(2).also { root.getLocationOnScreen(it) }
        val source = object : Backdrop {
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
                    c.drawRenderNode(node)
                    c.restore()
                }
            }
        }
        val host = ComposeView(activity)
        host.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        root.addView(host, ViewGroup.LayoutParams(1, 1))
        ComposeOwners.install(host)
        // Outside the composition, so that the host can close the modal as well
        val visibleState = mutableStateOf(true)
        var completed: (() -> Unit)? = null
        val dismiss: (() -> Unit) -> Unit = { action ->
            if (visibleState.value) {
                completed = action
                visibleState.value = false
            }
        }
        host.setContent {
            val visible = visibleState.value
            LaunchedEffect(visible) {
                if (!visible) {
                    delay(exitMs)
                    val action = completed
                    root.post {
                        root.removeView(host)
                        if (!activity.isFinishing && !activity.isDestroyed) action?.invoke()
                        onClosed?.run()
                    }
                }
            }
            GlasmioTheme(isDark = dark, colors = defaultGlassColors(dark, Color(accent)),
                appearance = GlasmioAppearanceStore.appearance(activity)) {
                content(source, visible, dismiss)
            }
        }
        return Runnable { dismiss {} }
    }
}

object GlasmioNativeWindows {
    fun interface OnSearch { fun search(query: String) }

    /**
     * Telegram's sheet of actions (a title, an optional message and its items) as Glasmio's
     * action sheet in its bottom sheet: grouped rows with their icons, the destructive ones in
     * Glasmio's red, a check by the [selected] one. [onItem] runs once the sheet is gone, then
     * [onClosed], which also runs when it is closed without a choice. The returned [Runnable]
     * closes it from outside; null when it could not be shown.
     */
    @JvmStatic
    fun actionSheet(activity: Activity, title: String?, message: String?, labels: Array<String?>,
                    icons: Array<android.graphics.drawable.Drawable?>, destructive: BooleanArray,
                    selected: Int, dark: Boolean, accent: Int,
                    onItem: GlasmioStatisticsDialog.OnSelect, onClosed: Runnable): Runnable? =
        GlasmioModalHost.open(activity, dark, accent, 650, onClosed) { backdrop, visible, dismiss ->
            GlasmioBottomSheet(
                onDismissRequest = { dismiss {} }, backdrop = backdrop,
                visible = visible, title = title ?: "", fitContent = true,
            ) {
                val chrome = LocalGlasmioSheetContentPadding.current
                val maxBodyHeight = (LocalConfiguration.current.screenHeightDp * 0.7f).dp
                val rows: @Composable ColumnScope.() -> Unit = {
                    var first = true
                    labels.forEachIndexed { index, label ->
                        if (label == null) return@forEachIndexed
                        val icon = icons.getOrNull(index)
                        val red = destructive.getOrElse(index) { false }
                        val colors = io.github.neoruaa.glasmio.core.LocalGlassColors.current
                        val tint = if (red) colors.destructive else colors.content
                        GlasmioListRow(
                            title = label,
                            titleColor = if (red) colors.destructive else Color.Unspecified,
                            showTopSeparator = !first, showDisclosure = false,
                            leading = icon?.let { drawable ->
                                { androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
                                    drawIntoCanvas {
                                        val bounds = android.graphics.Rect(drawable.bounds)
                                        val filter = drawable.colorFilter
                                        try {
                                            drawable.colorFilter = android.graphics.PorterDuffColorFilter(
                                                android.graphics.Color.argb(
                                                    (tint.alpha * 255).toInt(), (tint.red * 255).toInt(),
                                                    (tint.green * 255).toInt(), (tint.blue * 255).toInt()),
                                                android.graphics.PorterDuff.Mode.SRC_IN)
                                            drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                                            drawable.draw(it.nativeCanvas)
                                        } finally {
                                            drawable.bounds = bounds
                                            drawable.colorFilter = filter
                                        }
                                    }
                                } }
                            },
                            trailing = if (index == selected) {
                                { SfIcon("checkmark", null, tint = colors.accent) }
                            } else null,
                            onClick = { dismiss { onItem.select(index) } },
                        )
                        first = false
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(chrome)
                        .heightIn(max = maxBodyHeight)
                        .clipToBounds()
                        .verticalScroll(rememberScrollState())
                ) {
                    if (title != null) {
                        GlasmioActionSheetContent(title = title, message = message, content = rows)
                    } else {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            GlasmioGroupedList(content = rows)
                        }
                    }
                }
            }
        }

    /** Currency-style list with real typeface previews, including imported Android fonts. */
    @JvmStatic
    fun fontPicker(activity: Activity, title: String, names: Array<String>,
                   previews: Array<android.graphics.Typeface?>, selected: Int,
                   cancel: String, dark: Boolean, accent: Int,
                   onSelect: GlasmioStatisticsDialog.OnSelect): Boolean =
        GlasmioModalHost.show(activity, dark, accent, exitMs = 450) { backdrop, visible, dismiss ->
            GlasmioAlertDialog(
                title = title, visible = visible, backdrop = backdrop,
                onDismissRequest = { dismiss {} },
                buttonLayout = GlasmioAlertButtonLayout.Stacked,
                buttons = listOf(GlasmioAlertButtonSpec(cancel, { dismiss {} }, GlasmioAlertButtonRole.Cancel))
            ) {
                val maxHeight = minOf(360.dp, (LocalConfiguration.current.screenHeightDp * 0.52f).dp)
                Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)
                    .clipToBounds().verticalScroll(rememberScrollState())) {
                    names.forEachIndexed { index, name ->
                        val typeface = previews.getOrNull(index)
                        val family = remember(typeface) {
                            typeface?.let { androidx.compose.ui.text.font.FontFamily(it) }
                        }
                        GlasmioListRow(
                            titleContent = {
                                Text(
                                    text = if (index == selected) "✓  $name" else name,
                                    style = if (family == null) IosTypography.body
                                        else IosTypography.body.copy(fontFamily = family),
                                    color = io.github.neoruaa.glasmio.core.LocalGlassColors.current.content,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            },
                            showTopSeparator = index != 0,
                            showDisclosure = true,
                            onClick = { dismiss { onSelect.select(index) } },
                        )
                    }
                }
            }
        }

    /** The same alert, list rows and full-width footer as the currency picker. */
    @JvmStatic
    fun menu(activity: Activity, title: String, message: String?, items: Array<out CharSequence?>?,
             labels: Array<String>, roles: IntArray, dark: Boolean, accent: Int,
             onItem: GlasmioStatisticsDialog.OnSelect, onButton: GlasmioStatisticsDialog.OnSelect): Boolean =
        GlasmioModalHost.show(activity, dark, accent, exitMs = 450) { backdrop, visible, dismiss ->
            val buttons = labels.mapIndexed { index, label ->
                GlasmioAlertButtonSpec(label, { dismiss { onButton.select(index) } },
                    when (roles.getOrElse(index) { 0 }) {
                        1 -> GlasmioAlertButtonRole.Cancel
                        2 -> GlasmioAlertButtonRole.Destructive
                        else -> GlasmioAlertButtonRole.Default
                    })
            }
            GlasmioAlertDialog(title = title, message = message, visible = visible,
                backdrop = backdrop, onDismissRequest = { dismiss {} },
                buttonLayout = GlasmioAlertButtonLayout.Stacked, buttons = buttons) {
                if (items != null) {
                    Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        items.forEachIndexed { index, item ->
                            if (item != null) GlasmioListRow(title = item.toString(),
                                showTopSeparator = items.take(index).any { it != null },
                                showDisclosure = true, onClick = { dismiss { onItem.select(index) } })
                        }
                    }
                }
            }
        }

    /** Native alert for simple text and action dialogs; callbacks run after exit. */
    @JvmStatic
    fun alert(activity: Activity, title: String, message: String, close: String,
              positive: String, action: Runnable, extra: String?, extraAction: Runnable?,
              dark: Boolean, accent: Int) {
        GlasmioModalHost.show(activity, dark, accent, exitMs = 450) { backdrop, visible, dismiss ->
            val buttons = buildList {
                if (extra != null && extraAction != null) {
                    add(GlasmioAlertButtonSpec(extra, { dismiss { extraAction.run() } }))
                }
                add(GlasmioAlertButtonSpec(positive, { dismiss { action.run() } }))
                add(GlasmioAlertButtonSpec(close, { dismiss {} }, GlasmioAlertButtonRole.Cancel))
            }
            GlasmioAlertDialog(title = title, message = message, visible = visible,
                backdrop = backdrop, onDismissRequest = { dismiss {} }, buttonLayout = GlasmioAlertButtonLayout.Stacked, buttons = buttons)
        }
    }

    /** Keep long reports scrollable and selectable without a hand-drawn Android alert. */
    @JvmStatic
    fun textDialog(activity: Activity, title: String, report: String, close: String,
                   copy: String, copyAction: Runnable, extra: String?, extraAction: Runnable?,
                   dark: Boolean, accent: Int) {
        GlasmioModalHost.show(activity, dark, accent, exitMs = 450) { backdrop, visible, dismiss ->
            val buttons = buildList {
                if (extra != null && extraAction != null) {
                    add(GlasmioAlertButtonSpec(extra, { dismiss { extraAction.run() } }))
                }
                add(GlasmioAlertButtonSpec(copy, { dismiss { copyAction.run() } }))
                add(GlasmioAlertButtonSpec(close, { dismiss {} }, GlasmioAlertButtonRole.Cancel))
            }
            GlasmioAlertDialog(title = title, visible = visible, backdrop = backdrop,
                onDismissRequest = { dismiss {} }, buttonLayout = GlasmioAlertButtonLayout.Stacked, buttons = buttons) {
                val maxHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.45f).dp
                Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState())) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(report, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            }
        }
    }

    /** Native field alert with prefilled, numeric and multiline variants. */
    @JvmStatic
    fun editText(activity: Activity, title: String, message: String?, hint: String,
                 initial: String?, kind: Int, positive: String, cancel: String,
                 dark: Boolean, accent: Int, callback: OnSearch): Boolean =
        GlasmioModalHost.show(activity, dark, accent, exitMs = 450) { backdrop, visible, dismiss ->
            var value by remember { mutableStateOf(TextFieldValue(initial.orEmpty())) }
            GlasmioAlertDialog(title = title, message = message, visible = visible, backdrop = backdrop,
                onDismissRequest = { dismiss {} }, buttonLayout = GlasmioAlertButtonLayout.Stacked,
                buttons = listOf(
                    GlasmioAlertButtonSpec(positive, { val text = value.text; dismiss { callback.search(text) } }),
                    GlasmioAlertButtonSpec(cancel, { dismiss {} }, GlasmioAlertButtonRole.Cancel)
                )) {
                GlasmioAlertFieldGroup {
                    GlasmioAlertTextField(value = value, onValueChange = { next ->
                        if (kind != 1 && kind != 2 || next.text.all { it in '0'..'9' || kind == 2 && it == '.' }) value = next
                    }, placeholder = hint, singleLine = kind != 3, maxLines = if (kind == 3) 2 else 1,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = when (kind) {
                            1 -> androidx.compose.ui.text.input.KeyboardType.Number
                            2 -> androidx.compose.ui.text.input.KeyboardType.Decimal
                            else -> androidx.compose.ui.text.input.KeyboardType.Text
                        }))
                }
            }
        }

    @JvmStatic
    fun input(activity: Activity, title: String, message: String?, hint: String, positive: String, cancel: String,
              dark: Boolean, accent: Int, callback: OnSearch) {
        GlasmioModalHost.show(activity, dark, accent, exitMs = 450) { backdrop, visible, dismiss ->
            var value by remember { mutableStateOf(TextFieldValue()) }
            GlasmioAlertDialog(title = title, message = message, visible = visible, backdrop = backdrop,
                onDismissRequest = { dismiss {} }, buttonLayout = GlasmioAlertButtonLayout.Stacked, buttons = listOf(
                    GlasmioAlertButtonSpec(positive, { val text = value.text.trim(); dismiss { callback.search(text) } }),
                    GlasmioAlertButtonSpec(cancel, { dismiss {} }, GlasmioAlertButtonRole.Cancel)
                )) {
                GlasmioAlertFieldGroup {
                    GlasmioAlertTextField(value = value, onValueChange = { value = it }, placeholder = hint)
                }
            }
        }
    }

    @JvmStatic
    fun search(activity: Activity, title: String, hint: String, search: String, cancel: String,
               dark: Boolean, accent: Int, callback: OnSearch) {
        GlasmioModalHost.show(activity, dark, accent, exitMs = 450) { backdrop, visible, dismiss ->
            var query by remember { mutableStateOf(TextFieldValue()) }
            GlasmioAlertDialog(
                title = title, visible = visible, backdrop = backdrop,
                onDismissRequest = { dismiss {} },
                buttonLayout = GlasmioAlertButtonLayout.Stacked, buttons = listOf(
                    GlasmioAlertButtonSpec(search, { val value = query.text.trim(); dismiss { callback.search(value) } }),
                    GlasmioAlertButtonSpec(cancel, { dismiss {} }, GlasmioAlertButtonRole.Cancel),
                )
            ) {
                GlasmioAlertFieldGroup {
                    GlasmioAlertTextField(value = query, onValueChange = { query = it }, placeholder = hint)
                }
            }
        }
    }

    @JvmStatic
    fun report(activity: Activity, title: String, report: String, close: String, dark: Boolean, accent: Int) {
        GlasmioModalHost.show(activity, dark, accent) { backdrop, visible, dismiss ->
            GlasmioBottomSheet(
                onDismissRequest = { dismiss {} }, backdrop = backdrop,
                visible = visible, title = title, fitContent = true,
                topBar = {
                    GlasmioSheetTopToolbar(title = title, actions = {
                        GlasmioSheetToolbarButton(onClick = { dismiss {} }) { SfIcon("xmark", close) }
                    })
                }
            ) {
                // The native sheet overlays its toolbar on the body. Reserve its measured
                // chrome and navigation inset outside the scroll viewport so neither the
                // first nor the last row can end up underneath it.
                val chrome = LocalGlasmioSheetContentPadding.current
                val maxBodyHeight = (LocalConfiguration.current.screenHeightDp * 0.58f).dp
                Column(
                    Modifier.fillMaxWidth().padding(chrome)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .heightIn(max = maxBodyHeight)
                        .clipToBounds()
                        .verticalScroll(rememberScrollState())
                ) {
                    GlasmioGroupedList {
                        report.lineSequence().filter { it.isNotBlank() }.forEachIndexed { index, text ->
                            GlasmioListRow(title = text, showTopSeparator = index != 0, showDisclosure = false)
                        }
                    }
                }
            }
        }
    }
}

object GlasmioAppearanceSettings {
    @JvmStatic
    fun show(activity: Activity, dark: Boolean, accent: Int, title: String, diffusion: String,
             adaptive: String, reduce: String, clear: String, regular: String, tinted: String, close: String) {
        GlasmioModalHost.show(activity, dark, accent) { backdrop, visible, dismiss ->
            val a = GlasmioAppearanceStore.appearance(activity)
            GlasmioBottomSheet(
                onDismissRequest = { GlasmioAppearanceStore.save(activity); dismiss {} },
                backdrop = backdrop, visible = visible, fitContent = true, title = title,
                topBar = {
                    GlasmioSheetTopToolbar(title = title, actions = {
                        GlasmioSheetToolbarButton(onClick = {
                            GlasmioAppearanceStore.save(activity); dismiss {}
                        }) { SfIcon("xmark", close) }
                    })
                }
            ) {
                val chrome = LocalGlasmioSheetContentPadding.current
                val maxBodyHeight = (LocalConfiguration.current.screenHeightDp * 0.58f).dp
                // The margins are inside the scrolled (and clipped) area: the slider's thumb grows
                // as it is dragged, and the clip at the margins cut it off at the track's ends.
                Column(
                    Modifier.fillMaxWidth().padding(chrome)
                        .heightIn(max = maxBodyHeight)
                        .clipToBounds()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    GlasmioSectionTitle(diffusion)
                    GlasmioAdaptiveSlider(
                        value = a.glassDiffusion,
                        onValueChange = { GlasmioAppearanceStore.update(activity, GlasmioAppearanceStore.appearance(activity).copy(glassDiffusion = it.coerceIn(0f, 1f)), false) },
                        onValueChangeFinished = { GlasmioAppearanceStore.save(activity) },
                        backdrop = backdrop,
                        showLabels = true, labels = listOf(clear, regular, tinted),
                        enabled = !a.reduceTransparency,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(16.dp))
                    GlasmioGroupedList {
                        GlasmioListRow(title = adaptive, showTopSeparator = false, trailing = {
                            GlasmioSwitch(checked = a.adaptiveColorScheme,
                                onCheckedChange = { GlasmioAppearanceStore.update(activity, a.copy(adaptiveColorScheme = it)) },
                                backdrop = backdrop)
                        })
                        GlasmioListRow(title = reduce, trailing = {
                            GlasmioSwitch(checked = a.reduceTransparency,
                                onCheckedChange = { GlasmioAppearanceStore.update(activity, a.copy(reduceTransparency = it)) },
                                backdrop = backdrop)
                        })
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}
