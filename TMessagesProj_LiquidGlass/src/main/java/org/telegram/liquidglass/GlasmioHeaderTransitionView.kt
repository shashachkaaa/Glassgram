package org.telegram.liquidglass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Canvas as AndroidCanvas
import android.graphics.RenderNode
import android.view.View
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.GlasmioToolbarActionStyle
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderGroup
import io.github.neoruaa.glasmio.scaffold.GlasmioHostedHeaderGroup

/**
 * Hosts Glasmio's original HeaderGroup in the Android navigation layout.
 * The only Android drawing is the existing Telegram foreground artwork and
 * the actual page backdrop. No legacy glass drawable, outline or rim is drawn.
 */
class GlasmioHeaderTransitionView(context: Context) : AbstractComposeView(context) {
    class Piece(val bitmap: Bitmap, val left: Int, val top: Int, val width: Int, val height: Int, val tint: Int)
    class Endpoint(val pieces: Array<Piece>, val plain: Bitmap?, val plainX: Int, val plainY: Int)
    private class Frame(val id: Long, val from: Endpoint, val to: Endpoint,
                        val width: Int, val dark: Boolean, val accent: Int)

    private val slot = WindowRootSlot(this)
    private var frame by mutableStateOf<Frame?>(null)
    private var progress by mutableFloatStateOf(0f)
    private var tracking by mutableStateOf(false)
    private var started by mutableStateOf(false)
    private var requestedProgress = 0f
    private var ready = false
    private var settled = false
    private var sequence = 0L
    private var hostWidth = 0
    private var hostHeight = 0
    private var page: RenderNode? = null
    private val artworkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backdrop = SourceBackdrop().apply {
        source = SourceBackdrop.Source { canvas ->
            if (canvas.isHardwareAccelerated) page?.let { canvas.drawRenderNode(it) }
        }
    }

    init {
        visibility = View.GONE
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
    }

    fun attach(owner: View) = slot.attach(owner)
    fun detach() { clear(); slot.detach() }

    override fun onAttachedToWindow() {
        ComposeOwners.install(this)
        super.onAttachedToWindow()
    }

    fun begin(from: Endpoint, to: Endpoint, width: Int, dark: Boolean, accent: Int, interactive: Boolean) {
        ready = false
        settled = false
        requestedProgress = if (interactive) 0f else 1f
        tracking = interactive
        started = false
        progress = 0f
        frame = Frame(++sequence, from, to, width, dark, accent)
    }

    fun update(value: Float, interactive: Boolean) {
        tracking = interactive
        requestedProgress = if (interactive) value.coerceIn(0f, 1f) else 1f
        if (started && progress != requestedProgress) {
            settled = false
            progress = requestedProgress
        }
    }

    fun prepare(width: Int, height: Int): Boolean {
        val f = frame ?: return false
        if (!isAttachedToWindow || width <= 0 || height <= 0) return false
        // This detached host contains only the top navigation groups. Keep room
        // for the original Glasmio pulse, shadows and blur, not a full-screen layer.
        val bottom = maxOf(
            f.from.plainY + (f.from.plain?.height ?: 0),
            f.to.plainY + (f.to.plain?.height ?: 0),
            f.from.pieces.maxOfOrNull { it.top + it.height } ?: 0,
            f.to.pieces.maxOfOrNull { it.top + it.height } ?: 0
        )
        val bandHeight = (bottom + (80 * resources.displayMetrics.density).toInt()).coerceIn(1, height)
        Snapshot.sendApplyNotifications()
        if (hostWidth != width || hostHeight != bandHeight || isLayoutRequested || !ready) {
            hostWidth = width
            hostHeight = bandHeight
            measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(bandHeight, View.MeasureSpec.EXACTLY))
            layout(0, 0, width, bandHeight)
        }
        return ready
    }

    fun drawInto(canvas: AndroidCanvas, backdropNode: RenderNode) {
        if (!ready || !canvas.isHardwareAccelerated) return
        page = backdropNode
        // One explicit source revision is enough for Glasmio's backdrop observers.
        // Do not also mutate Compose snapshot state from inside the draw pass.
        backdrop.notifySourceChanged()
        draw(canvas)
        // Let the first frame actually present the source before retargeting the
        // native springs. A composition side-effect alone is not a drawn frame.
        if (!started) {
            started = true
            progress = requestedProgress
        }
    }

    fun isSettled(): Boolean = settled
    fun clear() {
        frame = null
        page = null
        ready = false
        started = false
        settled = false
    }

    private fun region(piece: Piece, width: Int): Int {
        val center = piece.left + piece.width * .5f
        return when {
            piece.left < width * .5f && piece.left + piece.width > width * .5f -> 1
            center < width * .5f -> 0
            else -> 2
        }
    }

    private fun group(pieces: List<Piece>, region: Int, endpoint: String,
                      density: androidx.compose.ui.unit.Density): GlasmioHeaderGroup? {
        if (pieces.isEmpty()) return null
        // The live capsules' frost and coat (LiquidButton): the "Glass material" settings
        val reduced = GlasmioAppearanceStore.current().reduceTransparency
        val frost = with(density) { GlasmioAppearanceStore.frost(5.dp.toPx(), density.density).toDp() }
        val faceFill = frame?.let { GlasmioAppearanceStore.faceFill(it.dark) } ?: 0
        val actions = pieces.mapIndexed { i, piece ->
            val actionKey = if (region == 2) pieces.lastIndex - i else i
            GlasmioHeaderAction(key = actionKey, visualKey = endpoint + ":" + i,
                contentDescription = "", enabled = true, onClick = {},
                hostedSurfaceColor = if (piece.tint == 0) null else Color(piece.tint),
                hostedWidthPx = piece.width,
                hostedLeftPx = piece.left - pieces.first().left,
                hostedFrostRadius = if (reduced || piece.tint != 0) null else frost,
                hostedFaceFill = if (piece.tint == 0 && faceFill != 0) Color(faceFill) else null) {
                val innerWidth = with(density) { (piece.width.toDp() - 20.dp).coerceAtLeast(1.dp) }
                Canvas(Modifier.width(innerWidth).height(with(density) { piece.height.toDp() })) {
                    drawIntoCanvas {
                        val c = it.nativeCanvas
                        c.drawBitmap(piece.bitmap, (size.width - piece.width) * .5f,
                            (size.height - piece.height) * .5f, artworkPaint)
                    }
                }
            }
        }
        return GlasmioHeaderGroup(region, actions,
            style = if (pieces.size > 1) GlasmioToolbarActionStyle.Separated else GlasmioToolbarActionStyle.Merged)
    }

    @Composable
    override fun Content() {
        val f = frame ?: return
        key(f.id) {
            val p = progress
            val from = remember(f) { (0..2).map { side -> f.from.pieces.filter { region(it, f.width) == side } } }
            val to = remember(f) { (0..2).map { side -> f.to.pieces.filter { region(it, f.width) == side } } }
            val density = LocalDensity.current
            val oldGroups = remember(f, density) { (0..2).map { group(from[it], it, "from", density) } }
            val newGroups = remember(f, density) { (0..2).map { group(to[it], it, "to", density) } }
            val active = remember(f) { (0..2).filter { from[it].isNotEmpty() || to[it].isNotEmpty() }.toSet() }
            val completed = remember(f, p, tracking) { mutableSetOf<Int>() }
            // Driven by the page's slide, the groups go with it frame by frame: a spring of their own
            // lagged behind, and the page arrived while the buttons were still on their way.
            // Released (a finished slide), Glasmio's own spring settles what little is left.
            val motion = if (tracking && started) spring<Float>(dampingRatio = 1f, stiffness = 6000f)
                else spring<Float>(dampingRatio = .75f, stiffness = 228.125102f)
            GlasmioTheme(isDark = f.dark, colors = defaultGlassColors(f.dark, Color(f.accent)),
                appearance = GlasmioAppearanceStore.appearance(context)) {
                GlasmioBackdropProvider(backdrop) {
                    Box(Modifier.fillMaxSize()) {
                        // Only the unboxed title is outside Glasmio's glass groups.
                        // It is transparent artwork, not a second glass surface.
                        val plainProgress by animateFloatAsState(p,
                            animationSpec = motion,
                            label = "GlasmioPlainHeaderTitle")
                        // A title that isn't inside a glass piece occupies the same
                        // center as the destination capsule. Do not show both labels
                        // through the incoming/outgoing glass during the handoff.
                        Plain(f.from, (1f - plainProgress * 2f).coerceIn(0f, 1f))
                        Plain(f.to, (plainProgress * 2f - 1f).coerceIn(0f, 1f))
                        for (side in active) {
                            val old = oldGroups[side]
                            val new = newGroups[side]
                            val source = from[side].ifEmpty { to[side] }
                            val target = to[side].ifEmpty { from[side] }
                            fun offset(pieces: List<Piece>): Float = when (side) {
                                0 -> pieces.first().left.toFloat()
                                2 -> (pieces.last().left + pieces.last().width - f.width).toFloat()
                                else -> (pieces.first().left + pieces.last().left +
                                    pieces.last().width - f.width) * .5f
                            }
                            val align = when (side) {
                                0 -> Alignment.TopStart
                                2 -> Alignment.TopEnd
                                else -> Alignment.TopCenter
                            }
                            val x by animateFloatAsState(offset(source) + (offset(target) - offset(source)) * p,
                                animationSpec = motion,
                                label = "GlasmioHeaderPositionX")
                            val y by animateFloatAsState(source.first().top + (target.first().top - source.first().top) * p,
                                animationSpec = motion,
                                label = "GlasmioHeaderPositionY")
                            val height by animateFloatAsState(source.first().height + (target.first().height - source.first().height) * p,
                                animationSpec = motion,
                                label = "GlasmioHeaderHeight")
                            Box(Modifier.align(align).absoluteOffset { IntOffset(x.roundToInt(), y.roundToInt()) }) {
                                // Present the source group once before its first gesture target.
                                // Glasmio triggers the stretch when the action signature changes.
                                GlasmioHostedHeaderGroup(old, new, p, started && tracking, height) {
                                    if (p >= 1f && !tracking && frame === f) {
                                        completed.add(side)
                                        if (completed.containsAll(active)) settled = true
                                    }
                                }
                            }
                        }
                    }
                }
            }
            SideEffect { if (frame === f) ready = true }
            SideEffect { if (frame === f && active.isEmpty()) settled = true }
        }
    }

    @Composable
    private fun Plain(endpoint: Endpoint, alpha: Float) {
        val node = endpoint.plain ?: return
        val density = LocalDensity.current
        Canvas(Modifier.absoluteOffset { IntOffset(endpoint.plainX, endpoint.plainY) }
            .size(with(density) { node.width.toDp() }, with(density) { node.height.toDp() })
            .graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f) }) {
            drawIntoCanvas { it.nativeCanvas.drawBitmap(node, 0f, 0f, artworkPaint) }
        }
    }
}
