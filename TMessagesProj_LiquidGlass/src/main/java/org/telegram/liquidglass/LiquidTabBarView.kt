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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationBarWithTrailingItem
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioSearchToolbar
import kotlin.math.roundToInt
import io.github.neoruaa.glasmio.ui.LocalGlasmioNavigationArtwork
import io.github.neoruaa.glasmio.ui.LocalGlasmioHiddenNavigationItem
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import android.view.GestureDetector
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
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
            // the circle is one tab standing for all: no tab's menu on it
            if (compactDriver.isCompact) return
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

    /* Compact bar and search circle, as Glasmio's demo bottom bar */

    private var compactEnabledState by mutableStateOf(false)
    private var searchEnabledState by mutableStateOf(false)
    private var searchLabel = "Search"
    private var searchPlaceholder = "Search"
    private var searchCancelLabel = "Cancel"
    private var searchListener: SearchListener? = null
    private var searchActiveState by mutableStateOf(false)
    private var searchQueryState by mutableStateOf(TextFieldValue())
    private var searchSourceBounds by mutableStateOf<Rect?>(null)

    /** The search the circle opens: a field at the bottom with a cross at its end, as in Glasmio's demo. */
    interface SearchListener {
        /** The circle was tapped: the host starts its search and calls [openSearch]. */
        fun onSearchRequested()

        fun onSearchQueryChanged(query: String)

        fun onSearchSubmitted(query: String)

        /** The cross: the host ends its search and calls [closeSearch]. */
        fun onSearchCancelled()
    }
    private val compactDriver = CompactScrollDriver()

    /**
     * Glasmio's scroll-away driver (GlasmioNavigationScrollState) fed by a RecyclerView instead
     * of Compose nested scroll: 64dp of a drag (or its fling) down turns the capsule into a
     * circle, as it did there; only the list's start, an overscroll past its end or a tap on
     * the circle bring the tabs back. In between, the bar shrinks by up to 5% as a hint.
     */
    private inner class CompactScrollDriver {
        var isCompact by mutableStateOf(false)
        var progress by mutableFloatStateOf(0f)
        var tracking by mutableStateOf(false)
        private var phase = INACTIVE
        private var initialProgress = 0f
        private var userSession = false
        private var decelerating = false
        private var lastAtStart = true

        private val activeDistancePx get() = 64f * resources.displayMetrics.density
        private val minimumRangePx get() = activeDistancePx * 1.5f

        fun onScrollState(state: Int) {
            when (state) {
                1 -> { // dragging
                    userSession = true
                    tracking = true
                    decelerating = false
                    phase = AWAITING
                    initialProgress = progress
                }
                2 -> if (userSession) { // settling: a fling
                    tracking = false
                    decelerating = true
                }
                else -> finish()
            }
        }

        fun onScrolled(dy: Float, atStart: Boolean, atEnd: Boolean, range: Float) {
            lastAtStart = atStart
            if (dy == 0f) return
            // The list brought all the way back to its top: the tabs come back, whether it was
            // dragged there or flung
            if (dy < 0f && atStart && (isCompact || progress != 0f)) {
                setEndpoint(false)
                phase = INACTIVE
                return
            }
            if (!userSession || phase == INACTIVE) return
            if (phase == AWAITING) {
                if (dy > 0f && atEnd && progress != 0f) {
                    setEndpoint(false)
                    phase = INACTIVE
                    return
                }
                // reverse interior motion never begins a new scroll-away
                if (dy < 0f || range < minimumRangePx) return
                phase = ACTIVE
                initialProgress = progress
            }
            if (atStart && dy < 0f && initialProgress != 0f) {
                setEndpoint(false)
                phase = INACTIVE
            } else if (progress != 1f) {
                progress = (progress + dy / activeDistancePx).coerceIn(.01f, 1f)
                if (progress == 1f) {
                    isCompact = true
                    phase = INACTIVE
                }
            }
        }

        fun finish() {
            if (!userSession) return
            userSession = false
            tracking = false
            decelerating = false
            phase = INACTIVE
            setEndpoint(!lastAtStart && kotlin.math.floor(progress) == 1f)
        }

        fun expand() {
            userSession = false
            tracking = false
            phase = INACTIVE
            setEndpoint(false)
        }

        private fun setEndpoint(compact: Boolean) {
            progress = if (compact) 1f else 0f
            isCompact = compact
        }
    }

    /** Lets the bar turn into a circle as the chats list scrolls ([onListScrolled]). */
    fun setCompactEnabled(enabled: Boolean) {
        if (compactEnabledState != enabled) {
            compactEnabledState = enabled
            if (!enabled) compactDriver.expand()
        }
    }

    /** A search circle at the bar's end, as in Glasmio's demo. */
    fun setSearchEnabled(enabled: Boolean, label: String, placeholder: String, cancelLabel: String) {
        searchLabel = label
        searchPlaceholder = placeholder
        searchCancelLabel = cancelLabel
        searchEnabledState = enabled
        if (!enabled) closeSearch()
    }

    fun setSearchListener(listener: SearchListener?) {
        searchListener = listener
    }

    /** The bar turns into the search field, grown from the circle, and the keyboard comes up. */
    fun openSearch() {
        if (!searchEnabledState || !useNativeNavigation()) return
        searchQueryState = TextFieldValue()
        searchActiveState = true
    }

    /** Back to the tabs; the field's text is dropped and the keyboard goes away. */
    fun closeSearch() {
        if (!searchActiveState) return
        searchActiveState = false
        searchQueryState = TextFieldValue()
        hideKeyboard()
    }

    fun isSearchActive(): Boolean = searchActiveState

    /** Takes the keyboard away and leaves the text, as the keyboard's search key does. */
    fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow(windowToken, 0)
        findFocus()?.clearFocus()
    }

    /** RecyclerView.SCROLL_STATE_* of the list under the bar. */
    fun onListScrollStateChanged(state: Int) {
        if (compactEnabledState && useNativeNavigation()) compactDriver.onScrollState(state)
    }

    /** The list under the bar moved by dy px (down is positive); range is all it can scroll, px. */
    fun onListScrolled(dy: Int, atStart: Boolean, atEnd: Boolean, range: Int) {
        if (compactEnabledState && useNativeNavigation()) {
            compactDriver.onScrolled(dy.toFloat(), atStart, atEnd, range.toFloat())
        }
    }

    /** Brings the tabs back from the circle. */
    fun expand() {
        compactDriver.expand()
    }

    private var swallowGesture = false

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
            swallowGesture = useNativeNavigation() && compactDriver.isCompact && !searchActiveState && !inCompactControl(event.x)
        }
        if (swallowGesture) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                swallowGesture = false
            }
            return true
        }
        if (useNativeNavigation()) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) nativeLongPressed = false
            nativeGesture.onTouchEvent(event)
        }
        return super.dispatchTouchEvent(event)
    }

    /** In the circles' columns at the bar's start and (with search) its end. */
    private fun inCompactControl(x: Float): Boolean {
        val slot = insetPx + 58f * resources.displayMetrics.density
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        val fromStart = if (rtl) width - x else x
        val fromEnd = width - fromStart
        return fromStart <= slot || (searchEnabledState && fromEnd <= slot)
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
            tabTicks.keys.retainAll(tabs.toSet())
        }
    }

    /** A redraw of each text tab of its own: an animated emoji in one title repaints that segment alone. */
    private val tabTicks = androidx.compose.runtime.mutableStateMapOf<View, Int>()

    /**
     * Repaints the tab [target] is in (or is), after it changed. On the segmented control (text tabs)
     * only that segment draws again, and the glass is not told: its backdrop holds no tab. Other
     * bars, or a view of no tab, repaint all of them, as [invalidateTabs].
     */
    fun invalidateTabOf(target: View) {
        if (textTabsState) {
            val tabs = tabsState
            var v: View? = target
            while (v != null) {
                if (tabs.contains(v)) {
                    val tab = v
                    androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
                        tabTicks[tab] = (tabTicks[tab] ?: 0) + 1
                    }
                    return
                }
                v = v.parent as? View
            }
        }
        invalidateTabs()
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
        if (textTabsState) {
            // one array while the widths stay: it keys the control's gestures
            val segmentWidths = remember(widths) { widths?.toFloatArray() }
            TextSegments(tabs, inset, segmentWidths)
            return
        }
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
                        flatSelection = true,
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
                        flatSelection = true,
                        content = tabsContent
                    )
                }
            }
        }
    }

    /**
     * Text tabs (the chats' folders, the profile's and the search's tabs) are Glasmio's segmented
     * control with a native glass track and flat moving selection, in equal cells or in cells as
     * wide as their titles, scrolling when they are more than the bar holds. Each segment shows the
     * Telegram tab (its title and badge). A long press on any segment is the tab's (the folder's
     * menu), and the press then belongs to it.
     */
    @Composable
    private fun TextSegments(tabs: List<View>, inset: Dp, widths: FloatArray?) {
        val dark = !lightState
        val accent = if (accentColorState == 0) Color(0xFF0088FF) else Color(accentColorState)
        val count = tabs.size
        val external = selectedIndexState.coerceIn(0, count - 1)
        var shown by remember(count) { mutableIntStateOf(external) }
        LaunchedEffect(external, resetTick) { shown = external }
        val shownState = rememberUpdatedState(shown)
        val externalState = rememberUpdatedState(external)
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        GlasmioTheme(isDark = dark, colors = defaultGlassColors(dark, accent),
            appearance = GlasmioAppearanceStore.appearance(context)) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(inset), contentAlignment = Alignment.Center) {
                val height = maxHeight
                // Titles of their own widths (the profile's tabs) get cells of their widths; more
                // of them than the bar holds make the control scroll, at its whole width
                val weights = widths?.takeIf { it.size == count && it.all { w -> w > 0f } }
                val total = weights?.sum() ?: 0f
                val scrolls = weights != null && total > constraints.maxWidth + 1f
                val scroll = rememberScrollState()
                val controlWidth = if (scrolls) with(LocalDensity.current) { total.toDp() } else maxWidth
                LaunchedEffect(shown, scrolls, count) {
                    if (scrolls && weights != null) {
                        var start = 0f
                        for (i in 0 until shown) start += weights[i]
                        val center = start + weights[shown] / 2f
                        val target = (if (rtl) total - center else center) - constraints.maxWidth / 2f
                        scroll.animateScrollTo(target.toInt().coerceIn(0, scroll.maxValue))
                    }
                }
                Box(Modifier.fillMaxWidth().height(height)
                    .then(if (scrolls) Modifier.horizontalScroll(scroll) else Modifier)) {
                Box(Modifier.width(controlWidth).height(height).pointerInput(count, rtl, weights) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed ||
                                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                            }
                            true
                        }
                        if (released == null) {
                            val x = if (rtl) size.width - down.position.x else down.position.x
                            listener?.onTabLongPress(segmentAt(x / size.width, weights, count))
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { it.consume() }
                                if (event.changes.none { it.pressed }) break
                            }
                        }
                    }
                }) {
                    GlasmioSegmentedControl(
                        items = List(count) { it to "" },
                        selected = shown,
                        onSelected = { index: Int ->
                            if (index == shownState.value) {
                                reselectListener?.onTabReselected(index)
                            } else {
                                shown = index
                                if (index != externalState.value) listener?.onTabSelected(index)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        backdrop = backdrop,
                        height = height,
                        segmentWeights = weights?.toList(),
                        glassTrack = true,
                        itemContent = { index: Int, _: Boolean ->
                            val view = tabs[index]
                            Canvas(Modifier.fillMaxSize()) {
                                tabsTick
                                tabTicks[view]
                                val w = view.width
                                val h = view.height
                                if (w > 0 && h > 0) drawIntoCanvas {
                                    val canvas = it.nativeCanvas
                                    canvas.save()
                                    canvas.translate((size.width - w) / 2f, (size.height - h) / 2f)
                                    canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
                                    view.draw(canvas)
                                    canvas.restore()
                                }
                            }
                        },
                    )
                }
                }
            }
        }
    }

    /** The segment at a fraction of the control's width, the cells sized by [weights] (equal without). */
    private fun segmentAt(fraction: Float, weights: FloatArray?, count: Int): Int {
        if (weights == null) return (fraction * count).toInt().coerceIn(0, count - 1)
        val total = weights.sum()
        var end = 0f
        for (i in weights.indices) {
            end += weights[i] / total
            if (fraction < end) return i
        }
        return count - 1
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
        val compactOn = compactEnabledState
        val compact = animateFloatAsState(
            targetValue = if (compactOn && compactDriver.isCompact) 1f else 0f,
            animationSpec = navigationSpring(.3f),
            label = "LiquidTabBarCompact",
        )
        val interior = compactOn && compactDriver.progress > 0f && compactDriver.progress < 1f
        val hint = animateFloatAsState(
            targetValue = if (interior) compactDriver.progress else 0f,
            animationSpec = navigationSpring(if (!interior) .3f else if (compactDriver.tracking) .1f else .5f),
            label = "LiquidTabBarScrollHint",
        )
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
                val morph = remember { Animatable(if (searchActiveState) 1f else 0f) }
                LaunchedEffect(searchActiveState) {
                    // Glasmio's search morph: critically damped, .45 s response
                    morph.animateTo(if (searchActiveState) 1f else 0f, spring(1f, 195f, .001f))
                }
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                Box(Modifier.fillMaxSize().padding(inset), contentAlignment = Alignment.Center) {
                    val onSelected: (Int) -> Unit = { index ->
                        if (index == SEARCH_KEY) {
                            searchListener?.onSearchRequested()
                        } else if (!nativeLongPressed) {
                            selected = index
                            if (index != external) listener?.onTabSelected(index)
                        }
                    }
                    val onReselect: (Int) -> Unit = { if (!nativeLongPressed) reselectListener?.onTabReselected(it) }
                    val barModifier = Modifier.fillMaxWidth().graphicsLayer {
                        // As the demo's bar gives way to the search field: it fades and shrinks
                        // toward its trailing bottom corner
                        val searchMorph = morph.value.coerceIn(0f, 1f)
                        alpha = 1f - searchMorph
                        val scale = 1f - .08f * searchMorph
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(if (rtl) 0f else 1f, 1f)
                    }.graphicsLayer {
                        // Glasmio's scroll hint: the whole bar, its circle included, 5% at most
                        val scale = 1f - .05f * hint.value
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin.Center
                    }
                    if (searchEnabledState) {
                        GlasmioNavigationBarWithTrailingItem(
                            items = items,
                            trailingItem = GlasmioTabItem(SEARCH_KEY, searchLabel, SfSymbol.Search),
                            selectedKey = selected,
                            onSelected = onSelected,
                            onReselect = onReselect,
                            onExpand = { compactDriver.expand() },
                            compactProgress = compact, compactSize = 44.dp,
                            modifier = barModifier,
                            backdrop = backdrop,
                            onItemBoundsChanged = { index, bounds ->
                                if (index != SEARCH_KEY) nativeBounds[index] = bounds
                                else if (!searchActiveState) searchSourceBounds = bounds
                            },
                        )
                    } else {
                        GlasmioNavigationBar(
                            items = items, selectedKey = selected,
                            onSelected = onSelected,
                            onReselect = onReselect,
                            onExpand = { compactDriver.expand() }, compactProgress = compact, compactSize = 44.dp,
                            modifier = barModifier,
                            backdrop = backdrop,
                            onItemBoundsChanged = { index, bounds -> nativeBounds[index] = bounds },
                        )
                    }
                    if (searchActiveState || morph.value > 0f) {
                        SearchField(morph, backdrop)
                    }
                }
            }
        }
    }

    /**
     * Glasmio's SearchBarLayer: the capsule grows leftwards from the search circle into the
     * field, and the cross appears at its end, on one spring with the bar giving way.
     */
    @Composable
    private fun SearchField(morph: Animatable<Float, *>, backdrop: Backdrop) {
        val direction = LocalLayoutDirection.current
        var originInWindow by remember { mutableStateOf<Offset?>(null) }
        val source = searchSourceBounds?.takeIf { it.width > 0f && it.height > 0f }
        val value = morph.value
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Box(
                Modifier
                    .onGloballyPositioned { originInWindow = it.positionInWindow() }
                    .graphicsLayer { alpha = morph.value.coerceIn(0f, 1f) }
                    .layout { measurable, constraints ->
                        val collapsed = 48.dp.roundToPx()
                        val maxWidth = constraints.maxWidth
                        val startWidth = source?.width ?: collapsed.toFloat()
                        val startHeight = source?.height ?: collapsed.toFloat()
                        val fraction = morph.value.coerceIn(0f, 1f)
                        val width = (startWidth + (maxWidth - startWidth) * fraction)
                            .roundToInt().coerceIn(1, maxWidth.coerceAtLeast(1))
                        val height = (startHeight + (collapsed - startHeight) * fraction).roundToInt().coerceAtLeast(1)
                        val envelopeHeight = maxOf(collapsed, startHeight.roundToInt())
                        val origin = originInWindow
                        val startX = if (source != null && origin != null) source.left - origin.x
                            else if (direction == LayoutDirection.Ltr) maxWidth - startWidth else 0f
                        val startCenter = if (source != null && origin != null) source.center.y - origin.y
                            else envelopeHeight / 2f
                        val x = (startX * (1f - fraction)).roundToInt()
                        val center = startCenter + (envelopeHeight / 2f - startCenter) * fraction
                        val placeable = measurable.measure(Constraints.fixed(width, height))
                        layout(maxWidth, envelopeHeight) { placeable.place(x, (center - height / 2f).roundToInt()) }
                    },
            ) {
                CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
                    GlasmioSearchToolbar(
                        query = searchQueryState,
                        onQueryChange = { query ->
                            val changed = query.text != searchQueryState.text
                            searchQueryState = query
                            if (changed) searchListener?.onSearchQueryChanged(query.text)
                        },
                        onSearch = { query ->
                            hideKeyboard()
                            searchListener?.onSearchSubmitted(query)
                        },
                        onCancel = { searchListener?.onSearchCancelled() },
                        cancelLabel = searchCancelLabel,
                        placeholder = searchPlaceholder,
                        autoFocus = searchActiveState,
                        morphProgress = value,
                        modifier = Modifier.fillMaxSize(),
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
        private const val SEARCH_KEY = -1
        private const val INACTIVE = 0
        private const val AWAITING = 1
        private const val ACTIVE = 2

        /** Glasmio's navigation spring: .8 damping, the given response, s. */
        private fun navigationSpring(response: Float) = spring<Float>(
            dampingRatio = .8f,
            stiffness = ((2.0 * Math.PI / response) * (2.0 * Math.PI / response)).toFloat(),
            visibilityThreshold = .0001f,
        )

        /** The glass needs RenderEffect; below Android 12 the bar stays Telegram's own. */
        @JvmStatic
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
}
