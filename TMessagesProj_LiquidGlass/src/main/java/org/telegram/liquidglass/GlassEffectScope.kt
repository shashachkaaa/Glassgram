package org.telegram.liquidglass

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.LayoutDirection
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScope
import io.github.neoruaa.glasmio.glass.render.RuntimeShader

/**
 * Public Glasmio effect scope for ordinary Android RenderNodes.
 * The Compose draw node owns its own atlas and capture; this adapter deliberately
 * uses the direct public blur/lens/effect API without relying on internal classes.
 */
internal class GlassEffectScope : BackdropEffectScope {
    override var density = 1f
    override var fontScale = 1f
    override var size = Size.Unspecified
    override var layoutDirection = LayoutDirection.Ltr
    override var shape: Shape = RectangleShape
    override var padding = 0f
    override var renderEffect: RenderEffect? = null

    private val shaders = mutableMapOf<String, RuntimeShader>()

    override fun obtainRuntimeShader(key: String, string: String): RuntimeShader =
        shaders.getOrPut(string) { RuntimeShader(string) }

    fun update(scope: DrawScope) {
        density = scope.density
        fontScale = scope.fontScale
        size = scope.size
        layoutDirection = scope.layoutDirection
    }

    fun resetEffects() {
        padding = 0f
        renderEffect = null
    }
}
