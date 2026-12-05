package org.telegram.liquidglass.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.render.Backdrop
import org.telegram.liquidglass.glassOuterShadow
import io.github.neoruaa.glasmio.glass.render.drawBackdrop
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import org.telegram.liquidglass.GlasmioAppearanceStore
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

/**
 * LiquidButton from the Kyant0/AndroidLiquidGlass catalog, unchanged in look and motion.
 *
 * Differences, for Telegram's buttons: the button is the glass alone, and its content stays
 * Telegram's views (icons, the avatar and the name), which follow it with the same transform
 * ([LiquidButtonMotion]); it is pressed through the [interactiveHighlight] its owner drives, as
 * the touches go to those views with their own clicks and long presses; its corners can be
 * smaller than a capsule's ([cornerRadius]), for cards; a wide button swells and stretches
 * by the catalog's 4dp along each side rather than by 4dp of its height on both, which grew
 * the full-width ones by tens of dp past the edges of their sheets; and its tint, surface and
 * corners are read as it is drawn, not composed, as its owner draws it at once after setting
 * them (a composition would come a frame later, after the owner's last drawing).
 */
@Composable
fun LiquidButton(
    backdrop: Backdrop,
    interactiveHighlight: InteractiveHighlight,
    modifier: Modifier = Modifier,
    isInteractive: Boolean = true,
    tint: () -> Color = { Color.Unspecified },
    surfaceColor: () -> Color = { Color.Unspecified },
    cornerRadius: () -> Dp = { Dp.Infinity },
    hasBackdrop: () -> Boolean = { true },
    isDark: Boolean = isSystemInDarkTheme()
) {
    val motion = remember { LiquidButtonMotion() }
    val dark = isDark
    val hasSource = hasBackdrop()
    val surface = surfaceColor()
    val tintColor = tint()
    val useMaterial = hasSource && (!surface.isSpecified || surface.alpha < 0.99f)
    val appearance = GlasmioAppearanceStore.appearance(LocalContext.current)
    // The uncoated glass doesn't read Glasmio's diffusion itself: its frost (5dp at Regular) and
    // its coat towards Tinted come from the "Glass material" settings, as every other glass's.
    val density = LocalDensity.current
    val frost = with(density) { GlasmioAppearanceStore.frost(5.dp.toPx(), density.density).toDp() }
    val faceFill = GlasmioAppearanceStore.faceFill(dark)
    val glassShape: () -> Shape = {
        val radius = cornerRadius()
        if (radius == Dp.Infinity) Capsule() else RoundedRectangle(radius)
    }
    val transform: (GraphicsLayerScope.() -> Unit)? = if (isInteractive) {
        {
            motion.update(size.width, size.height, 4f.dp.toPx(),
                interactiveHighlight.pressProgress, interactiveHighlight.offset)
            translationX = motion.translationX
            translationY = motion.translationY
            scaleX = motion.scaleX
            scaleY = motion.scaleY
        }
    } else null
    if (useMaterial) {
        GlasmioTheme(isDark = dark, colors = defaultGlassColors(dark, tintColor.takeIf { it.isSpecified } ?: Color(0xFF0088FF)), appearance = appearance) {
            GlassSurface(
                modifier = modifier.then(if (transform != null) Modifier.graphicsLayer(block = transform) else Modifier),
                backdrop = backdrop,
                shape = glassShape(),
                // An explicit transparent surface selects Glasmio's uncoated optical path.
                // The default RegularSmall recipe adds its own light/dark material fill.
                material = if (appearance.reduceTransparency) NavigationGlassMaterial.RegularSmall else null,
                navigationSurfaceColor = if (appearance.reduceTransparency) null else Color.Transparent,
                navigationSurfaceAlphaMultiplier = 1f,
                frostRadius = if (appearance.reduceTransparency) null else frost,
                sampleBackdrop = true,
                preserveBackdropColors = true,
                content = {
                    if (faceFill != 0) {
                        Box(Modifier.fillMaxSize().background(Color(faceFill), glassShape()))
                    }
                    // Only an explicitly colored action may tint the glass. The legacy
                    // theme background is not a tint for ordinary navigation buttons.
                    if (tintColor.isSpecified && tintColor.alpha > 0f) {
                        Box(Modifier.fillMaxSize().background(tintColor, glassShape()))
                    }
                },
            )
        }
    } else {
        Box(modifier.drawBackdrop(
            backdrop = backdrop,
            shape = glassShape,
            effects = {},
            shadow = glassOuterShadow(),
            layerBlock = transform,
            onDrawSurface = {
                val fill = surfaceColor()
                val tintFill = tint()
                if (fill.isSpecified) drawRect(fill)
                else if (tintFill.isSpecified) drawRect(tintFill)
            },
        ))
    }
}

/**
 * The catalog's LiquidButton layerBlock: pressed, the button swells by 4dp, leans towards the
 * finger as it moves (a tanh of the drag, at most the button's smaller size) and stretches
 * along the drag. Scaled about the button's middle, as a graphics layer is.
 */
class LiquidButtonMotion {
    var scaleX = 1f
        private set
    var scaleY = 1f
        private set
    var translationX = 0f
        private set
    var translationY = 0f
        private set

    fun update(width: Float, height: Float, fourDp: Float, progress: Float, offset: Offset) {
        if (width <= 0f || height <= 0f) {
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            translationY = 0f
            return
        }
        // The catalog swells by 4dp of the height on both axes; along each side here (see above)
        val swell = fourDp * progress
        val scaleBaseX = 1f + swell / width
        val scaleBaseY = 1f + swell / height

        val maxOffset = min(width, height)
        val initialDerivative = 0.05f
        translationX = maxOffset * tanh(initialDerivative * offset.x / maxOffset)
        translationY = maxOffset * tanh(initialDerivative * offset.y / maxOffset)

        val maxDimension = max(width, height)
        val offsetAngle = atan2(offset.y, offset.x)
        scaleX = scaleBaseX + fourDp / width * min(1f, abs(cos(offsetAngle) * offset.x / maxDimension))
        scaleY = scaleBaseY + fourDp / height * min(1f, abs(sin(offsetAngle) * offset.y / maxDimension))
    }
}
