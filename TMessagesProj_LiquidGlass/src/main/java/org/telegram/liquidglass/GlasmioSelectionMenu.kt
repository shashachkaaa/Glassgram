package org.telegram.liquidglass

import android.content.Context
import android.graphics.RenderNode
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem
import io.github.neoruaa.glasmio.ui.LocalGlasmioMenuPopupFocusable
import io.github.neoruaa.glasmio.ui.GlasmioTextSelectionLabels
import io.github.neoruaa.glasmio.ui.GlasmioTextSelectionMenu

/**
 * Telegram's floating text toolbar (the actions over a text selection) as Glasmio's Edit Menu
 * ([GlasmioTextSelectionMenu]): a compact capsule of RegularMedium glass with the first actions
 * and a chevron that opens the rest as its cascading menu. Telegram keeps its menu, its action
 * mode and when the toolbar shows; this only presents it.
 *
 * The menu is composed in a full-size host over the window's root view (above the selection
 * and its handles), which lets every touch it does not hit through. Its glass refracts the
 * window's content under it: the root's other children, recorded by reference, so it follows
 * what they draw.
 */
class GlasmioSelectionMenu(private val anchor: View) {

    fun interface OnItem {
        fun click(index: Int)
    }

    private class Presentation(
        val primary: List<GlasmioCascadingMenuItem>,
        val more: List<GlasmioCascadingMenuItem>,
    )

    private var host: Host? = null
    private var root: ViewGroup? = null
    private var node: RenderNode? = null

    private val presentationState = mutableStateOf<Presentation?>(null)
    private val boundsState = mutableStateOf(Rect.Zero)
    private val expandedState = mutableStateOf(false)
    private val darkState = mutableStateOf(false)
    private val accentState = mutableIntStateOf(0)
    private val backdropState = mutableStateOf<Backdrop?>(null)
    private val labelsState = mutableStateOf(GlasmioTextSelectionLabels())

    private var onDismiss: Runnable? = null
    private var dismissed = true

    fun setStyle(dark: Boolean, accent: Int) {
        darkState.value = dark
        accentState.intValue = accent
    }

    fun setLabels(more: String, expanded: String, collapsed: String) {
        labelsState.value = GlasmioTextSelectionLabels(more = more, expanded = expanded, collapsed = collapsed)
    }

    /** Runs when the menu asks to go away by itself (Back while it shows). */
    fun setOnDismiss(listener: Runnable?) {
        onDismiss = listener
    }

    /**
     * The actions: the first [primaryCount] go in the capsule, the rest in its menu, with a
     * separator before each one [separatorBefore] marks. [symbols] are SF Symbols names (null
     * for none). [onItem] gets an action's index in these arrays.
     */
    fun setItems(titles: Array<String>, symbols: Array<String?>, enabled: BooleanArray,
                 separatorBefore: BooleanArray, primaryCount: Int, onItem: OnItem) {
        val items = titles.mapIndexed { index, title ->
            GlasmioCascadingMenuItem(
                title = title,
                systemName = symbols.getOrNull(index),
                separatorBefore = separatorBefore.getOrElse(index) { false } && index > primaryCount,
                enabled = enabled.getOrElse(index) { true },
                onClick = { onItem.click(index) },
            )
        }
        val count = primaryCount.coerceIn(0, items.size)
        presentationState.value = Presentation(items.take(count), items.drop(count))
    }

    /** Shows the menu over [left], [top], [right], [bottom]: the selection, in screen px. */
    fun show(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        val target = anchor.rootView as? ViewGroup ?: return false
        if (!anchor.isAttachedToWindow || target.width <= 0 || target.height <= 0) return false
        boundsState.value = Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
        val current = host
        if (current == null || root !== target || current.parent !== target) {
            current?.let { (it.parent as? ViewGroup)?.removeView(it) }
            val created = Host(anchor.context)
            target.addView(created, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            ComposeOwners.install(created)
            created.setViewTreeOnBackPressedDispatcherOwner(BackOwner())
            created.requestApplyInsets()
            host = created
            root = target
        }
        if (!expandedState.value || dismissed) recordBackdrop(target)
        dismissed = false
        expandedState.value = true
        return true
    }

    /** Moves a shown menu to the selection's new bounds, in screen px. */
    fun update(left: Int, top: Int, right: Int, bottom: Int) {
        boundsState.value = Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
    }

    /** Scales the menu back into the selection; [show] brings it back. */
    fun hide() {
        expandedState.value = false
    }

    /** As [hide], then takes the host away once the menu is gone. */
    fun dismiss() {
        dismissed = true
        expandedState.value = false
        if (host?.isAttachedToWindow != true) removeHost()
    }

    val isShowing: Boolean get() = expandedState.value && !dismissed

    private fun onClosed() {
        if (dismissed && !expandedState.value) {
            anchor.post { if (dismissed && !expandedState.value) removeHost() }
        }
    }

    private fun removeHost() {
        host?.let { (it.parent as? ViewGroup)?.removeView(it) }
        host = null
        root = null
        node?.discardDisplayList()
        node = null
        backdropState.value = null
    }

    /**
     * The window's content under the menu: the root's background and its other children. Those
     * go in by reference, so the record keeps up with them as they draw again.
     */
    private fun recordBackdrop(target: ViewGroup) {
        val record = node ?: RenderNode("GlasmioSelectionMenuSource").also { node = it }
        record.setPosition(0, 0, target.width, target.height)
        try {
            val canvas = record.beginRecording()
            try {
                target.background?.draw(canvas)
                for (i in 0 until target.childCount) {
                    val child = target.getChildAt(i)
                    if (child === host || child.visibility != View.VISIBLE) continue
                    canvas.save()
                    canvas.translate(child.left + child.translationX, child.top + child.translationY)
                    child.draw(canvas)
                    canvas.restore()
                }
            } finally {
                record.endRecording()
            }
        } catch (_: RuntimeException) {
            backdropState.value = null
            return
        }
        val origin = IntArray(2).also { target.getLocationOnScreen(it) }
        backdropState.value = object : Backdrop {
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
                    c.drawRenderNode(record)
                    c.restore()
                }
            }
        }
    }

    /** Back goes to Telegram, which ends the selection itself; the menu's own handler stays idle. */
    private class BackOwner : OnBackPressedDispatcherOwner {
        private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.CREATED }
        override val lifecycle: Lifecycle get() = registry
        override val onBackPressedDispatcher = OnBackPressedDispatcher()
    }

    private inner class Host(context: Context) : AbstractComposeView(context) {
        @Composable
        override fun Content() {
            val presentation = presentationState.value ?: return
            val backdrop = backdropState.value ?: return
            val dark = darkState.value
            val accent = accentState.intValue.let { if (it != 0) Color(it) else Color(0xFF0088FF) }
            val expanded by expandedState
            GlasmioTheme(
                isDark = dark,
                colors = defaultGlassColors(dark, accent),
                appearance = GlasmioAppearanceStore.appearance(context),
            ) {
                // The field ends its selection when its window loses focus: the "More" menu's
                // popup must not take it
                CompositionLocalProvider(LocalGlasmioMenuPopupFocusable provides false) {
                    GlasmioTextSelectionMenu(
                        selectionBounds = boundsState.value,
                        primaryActions = presentation.primary,
                        additionalItems = presentation.more,
                        onDismiss = {
                            expandedState.value = false
                            onDismiss?.run()
                        },
                        labels = labelsState.value,
                        backdrop = backdrop,
                        expanded = expanded,
                        onClosed = { onClosed() },
                    )
                }
            }
        }
    }

    companion object {
        @JvmStatic
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
