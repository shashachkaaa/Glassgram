package org.telegram.liquidglass

import android.os.Build
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.runtimeShaderEffect

/**
 * Clear glass: leave suitable background tones alone, compress only the range
 * that would fight the foreground. Operates on the backdrop, never the UI text.
 * The shader's knee is continuous and retains the backdrop's local hue.
 */
internal fun BackdropEffectScope.readableGlassTone(dark: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        colorControls(contrast = 0.78f, brightness = if (dark) -0.07f else 0.07f)
        return
    }
    runtimeShaderEffect("glassgramReadableTone", ReadableGlassShader, "content") {
        setFloatUniform("darkMaterial", if (dark) 1f else 0f)
    }
}

private const val ReadableGlassShader = """
    uniform shader content;
    uniform float darkMaterial;

    half4 main(float2 coord) {
        half4 sampleColor = content.eval(coord);
        float a = float(sampleColor.a);
        float3 rgb = clamp(float3(sampleColor.rgb) / max(a, 0.0001), 0.0, 1.0);
        float y = dot(rgb, float3(0.2126, 0.7152, 0.0722));
        if (darkMaterial > 0.5) {
            float excess = max(y - 0.38, 0.0);
            float mapped = y - excess * (excess / (excess + 0.12));
            rgb *= mapped / max(y, 0.0001);
        } else {
            float deficit = max(0.58 - y, 0.0);
            float mapped = y + deficit * (deficit / (deficit + 0.12));
            rgb = mix(rgb, float3(1.0), clamp((mapped - y) / max(1.0 - y, 0.0001), 0.0, 1.0));
        }
        return half4(half3(rgb * a), sampleColor.a);
    }
"""
