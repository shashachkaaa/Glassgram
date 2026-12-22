package org.telegram.liquidglass

import android.graphics.BlurMaskFilter
import android.graphics.RenderEffect
import android.os.Build
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.nativePaint
import androidx.compose.ui.unit.LayoutDirection
import io.github.neoruaa.glasmio.glass.render.asComposeShader
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import io.github.neoruaa.glasmio.glass.render.effects.blur
import io.github.neoruaa.glasmio.glass.render.effects.colorFilter
import io.github.neoruaa.glasmio.glass.render.effects.lens
import io.github.neoruaa.glasmio.glass.render.effects.vibrancy
import io.github.neoruaa.glasmio.glass.NavigationInnerShadowRenderer
import io.github.neoruaa.glasmio.glass.regularGlassFace
import io.github.neoruaa.glasmio.glass.render.highlight.Highlight
import io.github.neoruaa.glasmio.glass.render.isRuntimeShaderSupported
import kotlin.math.ceil
import kotlin.math.min

/**
 * Glasmio optical renderer for Telegram's existing View/RenderNode surfaces.
 * Uses the public effects API; Compose controls use the full native material pipeline.
 *
 * The caller owns the RenderNodes: it sets [renderEffect] on the node that records the
 * content behind the glass, enlarges that node by [padding] on every side, and calls
 * [drawHighlight] after the tint.
 */
class BackdropGlass {

    private val scope = GlassEffectScope()
    private val drawScope = CanvasDrawScope()

    private val highlightPaint = Paint().apply {
        style = PaintingStyle.Stroke
        color = Highlight.Default.style.color
        blendMode = Highlight.Default.style.blendMode
    }
    private var highlightOutline: Outline? = null
    private val clipPath = Path()
    private var highlightBlurRadius = -1f

    private var width = -1f
    private var height = -1f
    private var radii = FloatArray(4)
    private var density = 0f
    private var colorMode = -1
    private var blurRadius = -1f
    private var lensHeight = -1f
    private var lensAmount = -1f
    private var depthEffect = false
    private var chromaticAberration = false
    private var dark = false
    private var frost = -1f
    private var faceFill = 0
    private var opaque = 0
    private var built = false

    private var shape = AbsoluteRoundedCornerShape(0f)

    /** Effect for the node that records the content behind the glass, or null below Android 12. */
    var renderEffect: RenderEffect? = null
        private set

    /** How far the recorded content has to extend past the glass bounds, in px. */
    var padding: Float = 0f
        private set

    /**
     * Glass surface preset (bars, pills, buttons, sheets, menus): Glasmio's Regular material, as
     * its `GlassSurface` draws it. The frost and the edge refraction follow Glasmio's measured
     * geometry for the surface's shorter side, and the sampled backdrop gets Glasmio's Regular
     * face (its native color response with the material's fills), so a Telegram View's glass is
     * the same material as the Compose glass around it.
     *
     * @param radii corner radii in px: top-left, top-right, bottom-right, bottom-left
     * @param refractionHeight unused: the refracting band is Glasmio's for the surface's size
     * @param refractionAmount the screen's refraction strength; 24 dp is Glasmio's own
     * @param dark whether the glass sits on a dark theme
     * @param blur false when the content behind is blurred already, so only the lens bends it
     * @return true if [renderEffect] or [padding] changed
     */
    @JvmOverloads
    fun update(
        width: Float,
        height: Float,
        radii: FloatArray,
        density: Float,
        refractionHeight: Float,
        refractionAmount: Float,
        dark: Boolean,
        blur: Boolean = true
    ): Boolean {
        val extent = min(width, height) / density
        val strength = (refractionAmount / (DefaultRefractionAmount * density)).coerceIn(0f, 2f)
        return updateEffect(
            width, height, radii, density,
            COLOR_GLASMIO,
            if (blur) BlurRadius * density else 0f,
            glasmioRefractionHeight(extent) * density,
            glasmioRefractionAmount(extent) * density * strength,
            depthEffect = true,
            chromaticAberration = true,
            dark = dark
        )
    }

    /**
     * Builds the effect chain in the order the library requires: color filter, blur, lens.
     * Zero [blurRadius] or lens values skip that effect.
     *
     * @param colorMode one of [COLOR_NONE], [COLOR_CONTROLS_DARK], [COLOR_CONTROLS_LIGHT], [COLOR_VIBRANCY],
     *   [COLOR_GLASMIO]; the controls' modes and [COLOR_GLASMIO] get Glasmio's Regular face
     * @return true if [renderEffect] or [padding] changed
     */
    fun updateEffect(
        width: Float,
        height: Float,
        radii: FloatArray,
        density: Float,
        colorMode: Int,
        blurRadius: Float,
        lensHeight: Float,
        lensAmount: Float,
        depthEffect: Boolean,
        chromaticAberration: Boolean,
        dark: Boolean
    ): Boolean {
        // The "Glass material" settings: its frost, its coat towards Tinted, or a solid surface
        val frost = GlasmioAppearanceStore.frost(blurRadius, density)
        val faceFill = GlasmioAppearanceStore.faceFill(dark)
        val opaque = GlasmioAppearanceStore.opaqueSurface(dark)
        val cornersChanged = !this.radii.contentEquals(radii)
        val geometryChanged = cornersChanged || this.width != width || this.height != height || this.density != density
        if (built && !geometryChanged &&
            this.colorMode == colorMode && this.blurRadius == blurRadius &&
            this.lensHeight == lensHeight && this.lensAmount == lensAmount &&
            this.depthEffect == depthEffect && this.chromaticAberration == chromaticAberration &&
            this.dark == dark && this.frost == frost &&
            this.faceFill == faceFill && this.opaque == opaque
        ) {
            return false
        }
        this.width = width
        this.height = height
        if (cornersChanged) {
            this.radii = radii.copyOf()
            shape = AbsoluteRoundedCornerShape(radii[0], radii[1], radii[2], radii[3])
        }
        if (geometryChanged) highlightOutline = null
        this.density = density
        this.colorMode = colorMode
        this.blurRadius = blurRadius
        this.lensHeight = lensHeight
        this.lensAmount = lensAmount
        this.depthEffect = depthEffect
        this.chromaticAberration = chromaticAberration
        this.dark = dark
        this.frost = frost
        this.faceFill = faceFill
        this.opaque = opaque
        built = true

        scope.size = Size(width, height)
        scope.density = density
        scope.shape = shape
        scope.resetEffects()

        with(scope) {
            if (opaque != 0) {
                // Reduced transparency: nothing shows through, the glass is a plain surface
                colorFilter(ColorFilter.tint(Color(opaque), BlendMode.SrcAtop))
            } else {
                // Glasmio's face is a RuntimeShader (Android 13): below it, the old color response
                val face = usesGlasmioFace(colorMode) && isRuntimeShaderSupported()
                if (colorMode == COLOR_VIBRANCY && !face) vibrancy(saturation = 1.05f)
                if (frost > 0f) {
                    blur(frost)
                }
                if (lensHeight > 0f && lensAmount > 0f) {
                    if (face) {
                        // As Glasmio's GlassSurface refracts: one band at the edge, with depth
                        lens(lensHeight, lensAmount, depthEffect = depthEffect, chromaticAberration = chromaticAberration)
                    } else {
                        lens(lensHeight, lensAmount, depthEffect = depthEffect, chromaticAberration = chromaticAberration,
                            outerRefractionHeight = lensHeight * .20f,
                            outerRefractionAmount = lensAmount * .18f)
                    }
                }
                // After the optics, as Glasmio completes its material on the refracted sample
                if (face) regularGlassFace(if (dark) 1f else 0f)
                if (faceFill != 0) {
                    colorFilter(ColorFilter.tint(Color(faceFill), BlendMode.SrcAtop))
                }
            }
        }

        val scopeApi = scope
        renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            scopeApi.renderEffect?.asAndroidRenderEffect()
        } else {
            null
        }
        padding = scopeApi.padding
        return true
    }

    /**
     * Draws Glasmio's rim along the glass outline, at (0, 0): its native edges (the luminosity and
     * additive passes along the outline) and its upper highlight, as on its GlassSurface.
     */
    fun drawHighlight(canvas: android.graphics.Canvas) = drawRim(canvas, 1f, 1f)

    /**
     * Glasmio's rim, as [drawHighlight], at [alpha], its highlight's width and blur scaled by
     * [widthScale]. Every Telegram glass, with a backdrop or only a fill, is outlined by it.
     */
    fun drawRim(canvas: android.graphics.Canvas, alpha: Float, widthScale: Float) {
        // Glasmio blends these inside its material, under the face; drawn over the finished glass
        // at full strength they outlined Telegram's panels far brighter than Glasmio's own glass
        drawEdges(canvas, alpha * RimEdgeStrength)
        drawUpperHighlight(canvas, alpha * RimHighlightStrength, widthScale)
    }

    private var innerShadows: NavigationInnerShadowRenderer? = null

    /**
     * Glasmio's native glass edges along the outline, at (0, 0). Android 16 blends them on the
     * canvas; before it Glasmio folds them into its own material effect, which a View can't take,
     * so there only the highlight outlines the glass.
     */
    fun drawEdges(canvas: android.graphics.Canvas, alpha: Float) {
        if (!built || width <= 0f || height <= 0f || alpha <= 0f || !canvas.isHardwareAccelerated ||
            Build.VERSION.SDK_INT < 36) return
        val renderer = innerShadows ?: NavigationInnerShadowRenderer().also { innerShadows = it }
        drawScope.draw(scope, LayoutDirection.Ltr, Canvas(canvas), scope.size) {
            renderer.draw(this, shape, isDark = dark, alpha = alpha.coerceIn(0f, 1f))
        }
    }

    /** Glasmio's upper highlight (`Highlight.Default`, as its GlassSurface) along the outline, at (0, 0). */
    private fun drawUpperHighlight(canvas: android.graphics.Canvas, alpha: Float, widthScale: Float) {
        if (!built || width <= 0f || height <= 0f || alpha <= 0f || !canvas.isHardwareAccelerated) return
        val highlight = Highlight.Default
        drawScope.draw(scope, LayoutDirection.Ltr, Canvas(canvas), scope.size) {
            // The default shader's uniforms depend only on size, corners and density.
            // Keep the outline and shader while the backdrop scrolls or the rim fades.
            val outline = highlightOutline ?: shape.createOutline(size, layoutDirection, this).also {
                if (it is Outline.Rounded) {
                    clipPath.rewind()
                    clipPath.addRoundRect(it.roundRect)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    highlightPaint.shader = with(highlight.style) {
                        createShader(shape, scope)?.asComposeShader()
                    }
                }
                highlightOutline = it
            }

            highlightPaint.alpha = highlight.style.color.alpha * alpha.coerceIn(0f, 1f)
            highlightPaint.strokeWidth = ceil(min((highlight.width * widthScale).toPx(), size.minDimension / 2f)) * 2f
            val blurRadius = (highlight.blurRadius * widthScale).toPx()
            if (blurRadius != highlightBlurRadius) {
                highlightBlurRadius = blurRadius
                highlightPaint.nativePaint.maskFilter =
                    if (blurRadius > 0f) BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL) else null
            }

            val c = drawContext.canvas
            c.save()
            when (outline) {
                is Outline.Rounded -> c.clipPath(clipPath)
                is Outline.Rectangle -> c.clipRect(outline.rect)
                is Outline.Generic -> c.clipPath(outline.path)
            }
            c.drawOutline(outline, highlightPaint)
            c.restore()
        }
    }

    companion object {
        /** Blur radius under bars, pills and buttons, dp. */
        const val BlurRadius = 5f

        /** Blur radius under sheets and menus, dp: they cover content that should stay readable through them. */
        const val PanelBlurRadius = 5f

        /** Surfaces at least this tall and wide are treated as panels, dp. */
        const val PanelMinSize = 120f

        /** Blur and color controls need RenderEffect (Android 12); the lens needs RuntimeShader (Android 13). */
        @JvmStatic
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

        const val COLOR_NONE = 0
        const val COLOR_CONTROLS_DARK = 1
        const val COLOR_CONTROLS_LIGHT = 2
        const val COLOR_VIBRANCY = 3

        /** Glasmio's Regular material: its face on the sampled backdrop, no other color controls. */
        const val COLOR_GLASMIO = 4

        @JvmStatic
        fun usesGlasmioFace(colorMode: Int): Boolean =
            colorMode == COLOR_GLASMIO || colorMode == COLOR_CONTROLS_DARK || colorMode == COLOR_CONTROLS_LIGHT

        /** How much of Glasmio's native edges and of its upper highlight outline a Telegram glass. */
        private const val RimEdgeStrength = .35f
        private const val RimHighlightStrength = .6f

        /** Glasmio's refraction amount for a 50 dp control, dp: the strength a screen's 0.75 intensity means. */
        const val DefaultRefractionAmount = 24f

        /**
         * How much of Glasmio's inner refraction a Telegram surface takes. Glasmio splits it over
         * two rays (the inner and a softer outer one); one lens with all of it stretches the edges
         * far more than Glasmio's glass does. Glasmio's renderer softens every lens after that, this
         * one included (scripts/prepare_glasmio_glass.py).
         */
        private const val RefractionHeightScale = .8f
        private const val RefractionAmountScale = .5f

        /** Width of the refracting edge band for a surface whose shorter side is [extent] dp, in dp. */
        @JvmStatic
        fun glasmioRefractionHeight(extent: Float): Float = min(normalizedExtent(extent) * .25f, 20f) * RefractionHeightScale

        /** How far the edge band bends the backdrop for a surface of [extent] dp, in dp. */
        @JvmStatic
        fun glasmioRefractionAmount(extent: Float): Float = min(normalizedExtent(extent) * .5f, 60f) * RefractionAmountScale

        private fun normalizedExtent(extent: Float): Float = if (extent.isFinite() && extent > 0f) extent else 50f

        /** Alpha of the tint over the glass, so the backdrop stays visible like in ward. */
        @JvmStatic
        fun tintAlpha(dark: Boolean): Float = if (dark) 0.22f else 0.28f
    }
}

