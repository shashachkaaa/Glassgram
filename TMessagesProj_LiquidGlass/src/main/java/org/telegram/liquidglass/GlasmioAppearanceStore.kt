package org.telegram.liquidglass

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateOf
import io.github.neoruaa.glasmio.core.GlassAppearance

/**
 * Shared user settings for Glasmio-native components; no Telegram dependency in this module.
 *
 * Glasmio's own coated materials read the diffusion themselves. Every other glass of the client
 * (Telegram's Views through [BackdropGlass] / [GlassLayer], and the uncoated Compose buttons)
 * takes it from [frost], [faceFill] and [opaqueSurface] here, so the "Glass material" section
 * controls all of them. At the default (Regular, 0.5) these change nothing.
 */
object GlasmioAppearanceStore {
    private const val PREFS = "glassgram_glasmio_material"
    private val current = mutableStateOf(GlassAppearance())
    /**
     * The same as [current] in a plain field, for the glass of the Views: they read it on every
     * draw, and a read of the Compose state each time showed in the profile's frames.
     */
    @Volatile
    private var plain = GlassAppearance()
    private var loaded = false

    fun appearance(context: Context): GlassAppearance {
        if (!loaded) {
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val values = p.all
            val diffusion = (values["diffusion"] as? Number)?.toFloat()?.takeIf { it.isFinite() } ?: .5f
            current.value = GlassAppearance(
                glassDiffusion = diffusion.coerceIn(0f, 1f),
                adaptiveColorScheme = values["adaptive"] as? Boolean ?: false,
                reduceTransparency = values["reduce"] as? Boolean ?: false
            )
            plain = current.value
            loaded = true
        }
        return current.value
    }

    /** Loads the settings before the first glass is drawn by a View, which has no context to load them. */
    @JvmStatic
    @JvmOverloads
    fun init(context: Context, recovery: Boolean = false) {
        if (recovery) {
            // Session-only: never rewrite the saved appearance after a failed launch.
            plain = GlassAppearance(reduceTransparency = true)
            current.value = plain
            loaded = true
        } else {
            appearance(context)
        }
    }

    /** The settings as last loaded or changed. */
    @JvmStatic
    fun current(): GlassAppearance = plain

    fun update(context: Context, appearance: GlassAppearance, persist: Boolean = true) {
        val changed = current.value != appearance
        current.value = appearance
        plain = appearance
        if (persist) save(context)
        // Views draw their glass from cached effects: have them all draw again with the new ones.
        if (changed) findActivity(context)?.window?.decorView?.let(::invalidateTree)
    }

    fun save(context: Context) {
        val a = appearance(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("diffusion", a.glassDiffusion)
            .putBoolean("adaptive", a.adaptiveColorScheme)
            .putBoolean("reduce", a.reduceTransparency).apply()
    }

    /**
     * The frost (backdrop blur) of a glass whose default is [baseRadius] px, as Glasmio's diffusion
     * sets it: from none at Clear to the default at Regular, and denser up to Tinted. A backdrop
     * blurred beforehand ([baseRadius] 0) still frosts above Regular. No frost with reduced transparency.
     */
    @JvmStatic
    fun frost(baseRadius: Float, density: Float): Float {
        val a = plain
        if (a.reduceTransparency) return 0f
        val d = a.resolvedGlassDiffusion
        val base = baseRadius.coerceAtLeast(0f)
        return if (d <= .5f) base * 2f * d else base + (d - .5f) * 2f * TintedExtraFrost * density
    }

    /** The coat over the glass towards Tinted (none from Clear to Regular), ARGB; 0 for none. */
    @JvmStatic
    fun faceFill(dark: Boolean): Int {
        val a = plain
        if (a.reduceTransparency) return 0
        val t = ((a.resolvedGlassDiffusion - .5f) * 2f).coerceIn(0f, 1f)
        if (t <= 0f) return 0
        val alpha = Math.round(255 * TintedFillAlpha * t)
        return (alpha shl 24) or (if (dark) 0x202022 else 0xFFFFFF)
    }

    /** The solid surface glass becomes with reduced transparency, ARGB; 0 when it stays glass. */
    @JvmStatic
    fun opaqueSurface(dark: Boolean): Int =
        if (plain.reduceTransparency) (if (dark) 0xFF2C2C2E else 0xFFF2F2F7).toInt() else 0

    /** Added to the frost at Tinted, dp. */
    private const val TintedExtraFrost = 8f

    /** Opacity of the coat at Tinted. */
    private const val TintedFillAlpha = .45f

    private fun findActivity(context: Context): Activity? {
        var c: Context? = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }

    private fun invalidateTree(view: View) {
        view.invalidate()
        if (view is ViewGroup) for (i in 0 until view.childCount) invalidateTree(view.getChildAt(i))
    }
}
