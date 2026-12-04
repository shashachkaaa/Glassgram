package org.telegram.liquidglass

import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.render.Backdrop
import com.kyant.shapes.Capsule
import org.telegram.liquidglass.catalog.LiquidBottomTabs
import org.telegram.liquidglass.catalog.LocalLiquidBottomTabScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.layout.height
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.LocalGlasmioNavigationArtwork
import io.github.neoruaa.glasmio.ui.LocalGlasmioHiddenNavigationItem
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import android.view.GestureDetector
import android.view.MotionEvent

/**
 * Telegram's bottom tab bar drawn by LiquidBottomTabs, as in shashachkaaa/ward: the glass
 * capsule, the drop that rides between tabs, swells under the finger, can be dragged and
 * refracts the tabs it passes over, all from the Kyant0/AndroidLiquidGlass catalog.
 *
 * The tabs themselves stay Telegram's views (animated icons, counters, avatar); they live,
 * laid out but not drawn, in their old container, and are painted here into each slot. The
 * content behind the bar comes from a [Source] in the coordinates of its source view.
 *
 * Tabs that do not fit side by side, each as wide as its title ([setTabWidths]), scroll inside
 * the capsule under the same drop ([LiquidScrollTabs]).
 */
class LiquidTabBarView(context: Context) : AbstractComposeView(context) {

    /** Data and badge/avatar drawing from Telegram, not a second glass renderer. */
    interface NativeTab {
        fun isNativeMainTab(): Boolean
        fun nativeLabel(): String
        fun nativeSymbol(): String
        fun drawNativeAccessories(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float)
    }

    private val nativeBounds = mutableMapOf<Int, Rect>()
    private var hiddenNativeTab by mutableStateOf<Int?>(null)
    private var nativeLongPressed = false
    private val nativeGesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onLongPress(e: MotionEvent) {
            val location = IntArray(2)
            getLocationInWindow(location)
            val point = Offset(location[0] + e.x, location[1] + e.y)
            val index = nativeBounds.entries.firstOrNull { it.value.contains(point) }?.key ?: return
            nativeLongPressed = true
            listener?.onTabLongPress(index)
        }
    })
    private fun useNativeNavigation() = !textTabsState && tabWidthsState == null &&
        tabsState.isNotEmpty() && tabsState.all { it is NativeTab && it.isNativeMainTab() }

    interface Source {
        fun getSourceView(): View?

        /** Draws what is behind the bar, in [getSourceView] coordinates. */
        fun draw(canvas: Canvas)
    }

    interface Listener {
        fun onTabSelected(index: Int)

        fun onTabLongPress(index: Int)
    }

    /** A tap on the tab that is already selected (the chats list scrolls to the top on it). */
    fun interface ReselectListener {
        fun onTabReselected(index: Int)
    }

    private var source: Source? = null
    private var listener: Listener? = null
    private var reselectListener: ReselectListener? = null

    private var tabsState by mutableStateOf<List<View>>(emptyList())
    private var selectedIndexState by mutableIntStateOf(0)
    private var accentColorState by mutableIntStateOf(0)
    private var containerColorState by mutableIntStateOf(0)
    private var lightState by mutableStateOf(true)
    private var insetPx by mutableFloatStateOf(0f)
    private var tabsTick by mutableIntStateOf(0)
    private var backdropTick by mutableIntStateOf(0)
    private val sourceChanges = BackdropSourceChanges()
    private var resetTick by mutableIntStateOf(0)
    private var textTabsState by mutableStateOf(false)
    private var tabWidthsState by mutableStateOf<List<Float>?>(null)

    private val sourceLocation = IntArray(2)

    init {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
    }

    /**
     * The bar keeps the whole gesture once a finger is on it: it only claimed horizontal drags,
     * so moving the finger down let the screen below take the touch and the drop let go.
     */
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        if (useNativeNavigation()) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) nativeLongPressed = false
            nativeGesture.onTouchEvent(event)
        }
        return super.dispatchTouchEvent(event)
    }

    // Both tab strips attach a GONE host before knowing whether the titles fit.
    // AbstractComposeView will create its composition on the first measure when shown.
    override val shouldCreateCompositionOnAttachedToWindow: Boolean
        get() = visibility != View.GONE

    override fun onAttachedToWindow() {
        // Also used in Telegram's dialogs, whose windows have no lifecycle
        ComposeOwners.install(this)
        super.onAttachedToWindow()
    }

    /** Anchor the menu to Glasmio's measured interactive slot, not the hidden Android tab. */
    fun openNativeTabMenu(activity: android.app.Activity, tab: View,
                          entries: Array<GlasmioChoiceMenu.Entry>, dark: Boolean, accent: Int,
                          onClosed: Runnable?, title: String, expanded: String, collapsed: String): GlasmioChoiceMenu.Session? {
        if (!useNativeNavigation()) return null
        val index = tabsState.indexOf(tab)
        val slot = nativeBounds[index] ?: return null
        val position = IntArray(2)
        getLocationInWindow(position)
        val crop = android.graphics.Rect(
            kotlin.math.floor(slot.left - position[0]).toInt(),
            kotlin.math.floor(slot.top - position[1]).toInt(),
            kotlin.math.ceil(slot.right - position[0]).toInt(),
            kotlin.math.ceil(slot.bottom - position[1]).toInt())
        if (crop.isEmpty || tab.width <= 0 || tab.height <= 0) return null
        return GlasmioChoiceMenu.openTab(activity, this, crop, entries, dark, accent, onClosed,
            title, expanded, collapsed,
            GlasmioChoiceMenu.AnchorVisibility { hidden ->
                hiddenNativeTab = if (hidden) index else null
                invalidateTabs()
            },
            GlasmioChoiceMenu.AnchorArtwork { canvas, width, height ->
                val scale = minOf(width.toFloat() / tab.width, height.toFloat() / tab.height, 1f)
                canvas.save()
                canvas.translate((width - tab.width * scale) / 2f, (height - tab.height * scale) / 2f)
                canvas.scale(scale, scale)
                tab.draw(canvas)
                canvas.restore()
            })
    }

    fun setSource(source: Source?) {
        this.source = source
        invalidateBackdrop()
    }

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun setReselectListener(listener: ReselectListener?) {
        reselectListener = listener
    }

    /**
     * Puts the drop back on the selected tab, after the screen turned a choice down (a locked
     * folder): the selection did not change, so nothing else would move it back.
     */
    fun resetSelectedIndex() {
        resetTick++
    }

    fun setTabs(tabs: List<View>) {
        if (tabs != tabsState) {
            nativeBounds.clear()
            tabsState = ArrayList(tabs)
        }
    }

    fun setSelectedIndex(index: Int) {
        selectedIndexState = index
    }

    fun setAccentColor(color: Int) {
        accentColorState = color
    }

    /** 0 keeps the catalog's own 40% surface. */
    fun setContainerColor(color: Int) {
        containerColorState = color
    }

    fun setLight(light: Boolean) {
        lightState = light
    }

    /**
     * Tabs that are words, not icons (the chats list's folders): a wide drop, so it grows by a few
     * dp instead of the icons' third, the bar grows less, and the drop's lens is gentler and
     * without the rainbow fringe, which smeared the letters at its edges.
     */
    fun setTextTabs(textTabs: Boolean) {
        textTabsState = textTabs
    }

    /**
     * Each tab's width, px, for tabs that do not fit side by side: they scroll inside the capsule;
     * null puts them back side by side, in slots of one width.
     */
    fun setTabWidths(widths: FloatArray?) {
        val current = tabWidthsState
        if (widths == null) {
            if (current != null) tabWidthsState = null
        } else if (current == null || current.size != widths.size || widths.indices.any { widths[it] != current[it] }) {
            tabWidthsState = widths.toList()
        }
    }

    /** Space between this view's edges and the capsule, px. */
    fun setInset(px: Float) {
        insetPx = px
    }

    /** Repaints the tabs after one of the tab views changed. */
    fun invalidateTabs() {
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { tabsTick++ }
        // The moving lens samples the hidden tab artwork as well as the page.
        sourceChanges.notifyChanged()
        invalidate()
    }

    /** Repaints the glass after the content behind it moved. */
    fun invalidateBackdrop() {
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { backdropTick++ }
        sourceChanges.notifyChanged()
        invalidate()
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
            val source = source ?: return
            val sourceView = source.getSourceView() ?: return
            val coordinates = coordinates ?: return
            val position = coordinates.positionInWindow()
            // The bar and the drop swell and stretch as graphics layers; as with the library's own
            // backdrops, what is behind them must not: the glass shows it as it lies there
            // (their own scale, in their parent: not a whole screen's while it slides in)
            val w = coordinates.size.width.toFloat()
            val h = coordinates.size.height.toFloat()
            val parent = coordinates.parentLayoutCoordinates
            var sx = 1f
            var sy = 1f
            if (parent != null && w > 0f && h > 0f) {
                val origin = parent.localPositionOf(coordinates, Offset.Zero)
                sx = (parent.localPositionOf(coordinates, Offset(w, 0f)).x - origin.x) / w
                sy = (parent.localPositionOf(coordinates, Offset(0f, h)).y - origin.y) / h
            }
            if (sx <= 0f || sy <= 0f) {
                sx = 1f
                sy = 1f
            }
            sourceView.getLocationInWindow(sourceLocation)
            scale(1f / sx, 1f / sy, Offset.Zero) {
                translate(sourceLocation[0] - position.x, sourceLocation[1] - position.y) {
                    drawIntoCanvas { source.draw(it.nativeCanvas) }
                }
            }
        }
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

    @Composable
    override fun Content() {
        val tabs = tabsState
        if (tabs.isEmpty()) return
        val density = LocalDensity.current
        val inset = with(density) { insetPx.toDp() }

        if (useNativeNavigation()) {
            NativeNavigation(tabs.map { it as NativeTab }, inset)
            return
        }
        val widths = tabWidthsState?.takeIf { it.size == tabs.size }
        BoxWithConstraints(Modifier.fillMaxSize().padding(inset), contentAlignment = Alignment.Center) {
            val barHeight = maxHeight
            key(tabs.size, widths != null) {
                val external = selectedIndexState.coerceIn(0, tabs.size - 1)
                val reset = resetTick
                var shown by remember { mutableIntStateOf(external) }
                LaunchedEffect(external, reset) { shown = external }
                val shownState = rememberUpdatedState(shown)
                val selectedTabIndex = remember { { shownState.value } }
                val externalState = rememberUpdatedState(external)

                val onTabSelected: (Int) -> Unit = { index ->
                    shown = index
                    // Called for outside changes too; only report the user's own choice
                    if (index != externalState.value) listener?.onTabSelected(index)
                }
                val accentColor = Color(accentColorState)
                // As in ward: the bar spans the screen, and the catalog's 1000 makes the drop jump
                val stiffness = 320f
                val blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                val refracts = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                val containerColor = if (containerColorState != 0) Color(containerColorState) else Color.Unspecified
                val barGrowth = if (textTabsState) 8f.dp else 16f.dp
                val dropGrowth = if (textTabsState) 12f.dp else Dp.Unspecified
                val dropLensHeight = if (textTabsState) 6f.dp else 10f.dp
                val dropLensAmount = if (textTabsState) 8f.dp else 14f.dp
                val tabsContent: @Composable RowScope.() -> Unit = {
                    tabs.forEachIndexed { index, view ->
                        ViewTab(
                            view = view,
                            widthPx = widths?.get(index),
                            onClick = {
                                if (shown == index) {
                                    reselectListener?.onTabReselected(index)
                                } else {
                                    shown = index
                                }
                            },
                            onLongClick = { listener?.onTabLongPress(index) }
                        )
                    }
                }

                if (widths != null) {
                    LiquidScrollTabs(
                        selectedTabIndex = selectedTabIndex,
                        onTabSelected = onTabSelected,
                        backdrop = backdrop,
                        tabWidths = widths,
                        modifier = Modifier.fillMaxWidth(),
                        accentColor = accentColor,
                        stiffness = stiffness,
                        blurs = blurs,
                        refracts = refracts,
                        containerColor = containerColor,
                        isLightTheme = lightState,
                        barHeight = barHeight,
                        barGrowth = barGrowth,
                        dropGrowth = dropGrowth,
                        dropLensHeight = dropLensHeight,
                        dropLensAmount = dropLensAmount,
                        dropChromaticAberration = !textTabsState,
                        content = tabsContent
                    )
                } else {
                    LiquidBottomTabs(
                        selectedTabIndex = selectedTabIndex,
                        onTabSelected = onTabSelected,
                        backdrop = backdrop,
                        tabsCount = tabs.size,
                        modifier = Modifier.fillMaxWidth(),
                        accentColor = accentColor,
                        stiffness = stiffness,
                        blurs = blurs,
                        refracts = refracts,
                        containerColor = containerColor,
                        isLightTheme = lightState,
                        barHeight = barHeight,
                        barGrowth = barGrowth,
                        dropGrowth = dropGrowth,
                        dropLensHeight = dropLensHeight,
                        dropLensAmount = dropLensAmount,
                        dropChromaticAberration = !textTabsState,
                        content = tabsContent
                    )
                }
            }
        }
    }

    @Composable
    private fun NativeNavigation(tabs: List<NativeTab>, inset: Dp) {
        tabsTick
        val dark = !lightState
        val accent = if (accentColorState == 0) Color(0xFF0088FF) else Color(accentColorState)
        val items = tabs.mapIndexed { index, tab ->
            val symbol = when (tab.nativeSymbol()) {
                "NEWS" -> SfSymbol.RadioWaves
                "CALLS" -> SfSymbol.Microphone
                "CONTACTS", "PROFILE" -> SfSymbol.PersonFilled
                "SETTINGS" -> SfSymbol.Gearshape
                else -> SfSymbol.SquareStack
            }
            GlasmioTabItem(index, tab.nativeLabel(), symbol)
        }
        val compact = remember { mutableFloatStateOf(0f) }
        val external = selectedIndexState.coerceIn(tabs.indices)
        var selected by remember { mutableIntStateOf(external) }
        LaunchedEffect(external, resetTick) { selected = external }
        GlasmioTheme(isDark = dark, colors = defaultGlassColors(dark, accent),
            appearance = GlasmioAppearanceStore.appearance(context)) {
            // The same artwork is composed by Glasmio inside its visible tab content AND
            // its hidden refracted content. Nothing is drawn above the moving glass lens.
            CompositionLocalProvider(LocalGlasmioHiddenNavigationItem provides hiddenNativeTab,
                LocalGlasmioNavigationArtwork provides { key, modifier, iconSize ->
                val tab = tabs.getOrNull(key as? Int ?: -1)
                Canvas(modifier.size(iconSize)) {
                    tabsTick
                    if (tab != null) drawIntoCanvas {
                        tab.drawNativeAccessories(it.nativeCanvas, 0f, 0f, size.width, size.height)
                    }
                }
            }) {
                Box(Modifier.fillMaxSize().padding(inset), contentAlignment = Alignment.Center) {
                    GlasmioNavigationBar(
                        items = items, selectedKey = selected,
                        onSelected = { index ->
                            if (!nativeLongPressed) {
                                selected = index
                                if (index != external) listener?.onTabSelected(index)
                            }
                        },
                        onReselect = { if (!nativeLongPressed) reselectListener?.onTabReselected(it) },
                        onExpand = {}, compactProgress = compact, compactSize = 44.dp,
                        modifier = Modifier.fillMaxWidth(),
                        backdrop = backdrop,
                        onItemBoundsChanged = { index, bounds -> nativeBounds[index] = bounds },
                    )
                }
            }
        }
    }

    @Composable
    private fun RowScope.ViewTab(view: View, widthPx: Float?, onClick: () -> Unit, onLongClick: () -> Unit) {
        val scale = LocalLiquidBottomTabScale.current
        val density = LocalDensity.current
        val onClickState = rememberUpdatedState(onClick)
        val onLongClickState = rememberUpdatedState(onLongClick)
        Box(
            Modifier
                .clip(Capsule())
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onClickState.value() },
                        onLongPress = { onLongClickState.value() }
                    )
                }
                .fillMaxHeight()
                .then(
                    // A slot of one width, or as wide as the tab's title when they scroll
                    if (widthPx != null) Modifier.width(with(density) { widthPx.toDp() }) else Modifier.weight(1f)
                )
                .graphicsLayer {
                    val s = scale()
                    scaleX = s
                    scaleY = s
                }
                .drawBehind {
                    tabsTick
                    val w = view.width
                    val h = view.height
                    if (w > 0 && h > 0) {
                        drawIntoCanvas {
                            val canvas = it.nativeCanvas
                            canvas.save()
                            canvas.translate((size.width - w) / 2f, (size.height - h) / 2f)
                            // As a parent draws a child: a single-line title centered in its
                            // view (a text tab) is scrolled to the middle of its very wide line
                            canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
                            view.draw(canvas)
                            canvas.restore()
                        }
                    }
                }
        )
    }

    companion object {
        /** The glass needs RenderEffect; below Android 12 the bar stays Telegram's own. */
        @JvmStatic
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
}
