package org.telegram.liquidglass

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import io.github.neoruaa.glasmio.core.GlassAppearance

/** Shared user settings for Glasmio-native components; no Telegram dependency in this module. */
object GlasmioAppearanceStore {
    private const val PREFS = "glassgram_glasmio_material"
    private val current = mutableStateOf(GlassAppearance())
    private var loaded = false

    fun appearance(context: Context): GlassAppearance {
        if (!loaded) {
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            current.value = GlassAppearance(
                glassDiffusion = p.getFloat("diffusion", .5f).coerceIn(0f, 1f),
                adaptiveColorScheme = p.getBoolean("adaptive", false),
                reduceTransparency = p.getBoolean("reduce", false)
            )
            loaded = true
        }
        return current.value
    }

    fun update(context: Context, appearance: GlassAppearance, persist: Boolean = true) {
        current.value = appearance
        if (persist) save(context)
    }

    fun save(context: Context) {
        val a = appearance(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("diffusion", a.glassDiffusion)
            .putBoolean("adaptive", a.adaptiveColorScheme)
            .putBoolean("reduce", a.reduceTransparency).apply()
    }
}
