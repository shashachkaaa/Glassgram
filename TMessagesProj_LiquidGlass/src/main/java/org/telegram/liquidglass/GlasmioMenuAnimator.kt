package org.telegram.liquidglass

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.compose.ui.geometry.Rect
import io.github.neoruaa.glasmio.glass.LiquidMenuMorphMotion

/**
 * Drive the actual Glasmio spring channels with Android's animation clock.
 * The popup's existing layout is transformed to the animated incoming contour.
 * A synthetic anchor is used for legacy menus without source geometry; the outgoing
 * glass lobe is not rendered by this View adapter.
 */
object GlasmioMenuAnimator {
    @JvmStatic
    fun create(view: View, pivotX: Float, pivotY: Float, opening: Boolean): AnimatorSet {
        val clock = ValueAnimator.ofFloat(0f, 1f)
        clock.duration = 900L
        clock.interpolator = LinearInterpolator()
        var motion: LiquidMenuMorphMotion? = null
        var lastTime = 0L
        var w = 0f
        var h = 0f
        var baseX = view.translationX
        var baseY = view.translationY
        var canceled = false

        clock.addUpdateListener { a ->
            if (motion == null) {
                w = maxOf(view.width, view.measuredWidth).toFloat()
                h = maxOf(view.height, view.measuredHeight).toFloat()
                if (w <= 0f || h <= 0f) return@addUpdateListener
                val density = view.resources.displayMetrics.density
                val d = minOf(44f * density, w, h).coerceAtLeast(1f)
                val x = (w * pivotX).coerceIn(d / 2f, w - d / 2f)
                val y = (h * pivotY).coerceIn(d / 2f, h - d / 2f)
                val anchor = Rect(x - d / 2f, y - d / 2f, x + d / 2f, y + d / 2f)
                val m = LiquidMenuMorphMotion()
                m.initialize(anchor, Rect(0f, 0f, w, h), minOf(24f * density, w / 2f, h / 2f), density)
                if (!opening) {
                    m.retarget(true)
                    repeat(120) { if (!m.isExpandedSettled) m.advanceBy(1f / 60f) }
                }
                m.retarget(opening)
                motion = m
                lastTime = a.currentPlayTime
                baseX = view.translationX
                baseY = view.translationY
                view.pivotX = w / 2f
                view.pivotY = h / 2f
            }
            val m = motion ?: return@addUpdateListener
            val now = a.currentPlayTime
            // Integrate in bounded spring steps instead of feeding a dropped frame as one giant step.
            var remaining = ((now - lastTime).coerceAtLeast(0L) / 1000f).coerceAtMost(.10f)
            while (remaining > 0.0001f) {
                val step = minOf(remaining, 1f / 120f)
                m.advanceBy(step)
                remaining -= step
            }
            lastTime = now
            val frame = m.frame
            view.scaleX = (frame.bounds.width / w).coerceIn(.02f, 1.2f)
            view.scaleY = (frame.bounds.height / h).coerceIn(.02f, 1.2f)
            view.translationX = baseX + frame.bounds.center.x - w / 2f
            view.translationY = baseY + frame.bounds.center.y - h / 2f
            view.alpha = frame.contentProgress.coerceIn(0f, 1f)
            if (opening && m.isExpandedSettled && now < clock.duration) clock.end()
        }
        clock.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: Animator) { canceled = true }
            override fun onAnimationEnd(animation: Animator) {
                if (!canceled && opening) {
                    view.scaleX = 1f
                    view.scaleY = 1f
                    view.translationX = baseX
                    view.translationY = baseY
                    view.alpha = 1f
                } else if (!canceled) view.alpha = 0f
            }
        })
        if (opening) view.alpha = 0f
        return AnimatorSet().apply { playTogether(clock) }
    }
}
