package org.telegram.liquidglass

import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.view.View
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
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
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import org.telegram.liquidglass.catalog.LiquidBottomTabs
import org.telegram.liquidglass.catalog.LocalLiquidBottomTabOverlayScale
import org.telegram.liquidglass.catalog.LocalLiquidBottomTabScale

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

    fun setSource(source: Source?) {
        this.source = source
        backdropTick++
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
        tabsTick++
    }

    /** Repaints the glass after the content behind it moved. */
    fun invalidateBackdrop() {
        backdropTick++
    }

    private val backdrop = object : Backdrop {
        override val isCoordinatesDependent: Boolean = true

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
                // Side by side, the tabs' badges are drawn above the drop (LiquidTabBadge)
                val badgesApart = widths == null && tabs.any { it is LiquidTabBadge }
                val tabsContent: @Composable RowScope.() -> Unit = {
                    tabs.forEachIndexed { index, view ->
                        ViewTab(
                            view = view,
                            widthPx = widths?.get(index),
                            badgeApart = badgesApart,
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
                        overlay = if (badgesApart) {
                            { tabs.forEachIndexed { index, view -> BadgeTab(view, index) } }
                        } else null,
                        content = tabsContent
                    )
                }
            }
        }
    }

    @Composable
    private fun RowScope.ViewTab(view: View, widthPx: Float?, badgeApart: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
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
                            val badge = if (badgeApart) view as? LiquidTabBadge else null
                            badge?.setLiquidBadgeApart(true)
                            view.draw(canvas)
                            badge?.setLiquidBadgeApart(false)
                            canvas.restore()
                        }
                    }
                }
        )
    }

    /** A tab's badge, above the drop: the tab, drawn under it, only leaves the badge's place. */
    @Composable
    private fun RowScope.BadgeTab(view: View, index: Int) {
        val scale = LocalLiquidBottomTabOverlayScale.current
        Box(
            Modifier
                .fillMaxHeight()
                .weight(1f)
                .graphicsLayer {
                    val s = scale(index)
                    scaleX = s
                    scaleY = s
                }
                .drawBehind {
                    tabsTick
                    val badge = view as? LiquidTabBadge ?: return@drawBehind
                    val w = view.width
                    val h = view.height
                    if (w > 0 && h > 0) {
                        drawIntoCanvas {
                            val canvas = it.nativeCanvas
                            canvas.save()
                            canvas.translate((size.width - w) / 2f, (size.height - h) / 2f)
                            canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
                            badge.drawLiquidBadge(canvas)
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
