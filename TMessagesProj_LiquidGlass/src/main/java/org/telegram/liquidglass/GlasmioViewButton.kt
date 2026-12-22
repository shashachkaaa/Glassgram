package org.telegram.liquidglass

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.glass.GlassPressHighlight
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.GraphicsLayerBlockScope
import io.github.neoruaa.glasmio.glass.applyGlassDragScale
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.drawBackdrop
import org.telegram.liquidglass.catalog.InteractiveHighlight

/**
 * Glasmio's press deformation of a glass button ([applyGlassDragScale], with the native button
 * lift), worked out of a graphics layer: the button's Telegram content, drawn by its owner, takes
 * the same scale and shift as the glass under it.
 */
class GlasmioPressMotion {
    private val layer = GraphicsLayerBlockScope()

    val scaleX: Float get() = layer.scaleX
    val scaleY: Float get() = layer.scaleY
    val translationX: Float get() = layer.translationX
    val translationY: Float get() = layer.translationY

    /** For a button [width] by [height] px, pressed [progress] and dragged by [offset] px. */
    fun update(width: Float, height: Float, density: Float, progress: Float, offset: Offset) {
        layer.reset(Density(density), Size(width, height))
        if (width <= 0f || height <= 0f) return
        layer.applyGlassDragScale(progress, offset, nativeButtonLift = true)
    }
}

/**
 * A Telegram glass button as Glasmio's [GlassSurface]: its Regular material (or Prominent, in
 * the button's own color, for the filled ones), its rim and shadow, its press highlight where the
 * finger is, and its press deformation. The touches stay with the owner's views, which feed
 * [press]; the button is only the glass, under the content its owner draws.
 *
 * Tint, surface and corners are read as the button is drawn: the owner draws it at once after
 * setting them.
 */
@Composable
internal fun GlasmioViewButton(
    backdrop: Backdrop,
    press: InteractiveHighlight,
    modifier: Modifier = Modifier,
    tint: () -> Color = { Color.Unspecified },
    surfaceColor: () -> Color = { Color.Unspecified },
    cornerRadius: () -> Dp = { Dp.Infinity },
    hasBackdrop: () -> Boolean = { true },
    isDark: Boolean,
) {
    val surface = surfaceColor()
    val tintColor = tint()
    // A solid surface, or no picture behind, leaves nothing for glass to show
    val glass = hasBackdrop() && (!surface.isSpecified || surface.alpha < 0.99f)
    val radius = cornerRadius()
    val shape: Shape = if (radius == Dp.Infinity) Capsule() else RoundedRectangle(radius)
    val transform: GraphicsLayerScope.() -> Unit = {
        applyGlassDragScale(press.pressProgress, press.offset, nativeButtonLift = true)
    }
    if (glass) {
        var size by remember { mutableStateOf(IntSize.Zero) }
        val prominent = tintColor.isSpecified && tintColor.alpha > 0f
        val appearance = GlasmioAppearanceStore.appearance(LocalContext.current)
        GlasmioTheme(
            isDark = isDark,
            colors = defaultGlassColors(isDark, if (prominent) tintColor.copy(alpha = 1f) else Color(0xFF0088FF)),
            appearance = appearance
        ) {
            GlassSurface(
                modifier = modifier
                    .onSizeChanged { size = it }
                    .graphicsLayer(block = transform),
                backdrop = backdrop,
                shape = shape,
                emphasis = if (prominent) GlassEmphasis.Prominent else GlassEmphasis.Regular,
                // A filled button keeps its own color, as its owner set it
                navigationSurfaceColor = if (prominent) tintColor else null,
                pressHighlight = {
                    val progress = press.pressProgress
                    if (progress <= 0f || size.width <= 0 || size.height <= 0) null
                    else GlassPressHighlight(
                        progress = progress,
                        position = Offset(
                            (press.pressPosition.x / size.width).coerceIn(0f, 1f),
                            (press.pressPosition.y / size.height).coerceIn(0f, 1f)
                        ),
                        glowProgress = progress,
                    )
                },
                content = {},
            )
        }
    } else {
        // A plain filled button: its color in Glasmio's shape and shadow, moving as the glass does
        Box(
            modifier.drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {},
                shadow = glassOuterShadow(),
                layerBlock = transform,
                onDrawSurface = {
                    val fill = surfaceColor()
                    val tintFill = tint()
                    if (fill.isSpecified) drawRect(fill)
                    else if (tintFill.isSpecified) drawRect(tintFill)
                },
            )
        )
    }
}
