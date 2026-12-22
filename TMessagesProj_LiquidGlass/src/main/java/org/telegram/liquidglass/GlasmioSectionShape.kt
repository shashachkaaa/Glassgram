package org.telegram.liquidglass

import android.graphics.Path
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.capsule.ContinuousRoundedRectangle
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The outline of a group of Telegram's settings rows as Glasmio's grouped list draws it: its
 * continuous (G2) rounded rectangle, with [GROUP_RADIUS_DP] corners [GROUP_INSET_DP] in from the
 * screen's sides, in place of circular corners.
 */
object GlasmioSectionShape {

    /** GlasmioGroupedList's corner radius. */
    const val GROUP_RADIUS_DP = 26

    /** How far the Settings screen's groups stand in from its sides. */
    const val GROUP_INSET_DP = 16

    private data class Key(val width: Int, val height: Int, val top: Float, val bottom: Float)

    private val cache = LruCache<Key, Path>(24)

    /**
     * Sets [out] to [rect] with continuous corners: [topRadius] at its top, [bottomRadius] at its
     * bottom (0 for square ones), as large as the rectangle allows.
     */
    @JvmStatic
    fun set(out: Path, rect: RectF, topRadius: Float, bottomRadius: Float) {
        val width = rect.width().roundToInt()
        val height = rect.height().roundToInt()
        out.rewind()
        if (width <= 0 || height <= 0) return
        val key = Key(width, height, topRadius, bottomRadius)
        val base = cache.get(key) ?: build(width, height, topRadius, bottomRadius).also { cache.put(key, it) }
        out.set(base)
        out.offset(rect.left, rect.top)
    }

    /**
     * The side of the square each corner of the shape takes: the continuous curve reaches past
     * its radius along both edges.
     */
    @JvmStatic
    fun cornerExtent(radius: Float): Int = ceil(radius * 2f).toInt().coerceAtLeast(1)

    private fun build(width: Int, height: Int, topRadius: Float, bottomRadius: Float): Path {
        val w = width.toFloat()
        val h = height.toFloat()
        var top = topRadius.coerceAtLeast(0f)
        var bottom = bottomRadius.coerceAtLeast(0f)
        val half = w / 2f
        top = min(top, half)
        bottom = min(bottom, half)
        if (top + bottom > h) {
            val scale = h / (top + bottom)
            top *= scale
            bottom *= scale
        }
        val shape = ContinuousRoundedRectangle(CornerSize(top), CornerSize(top), CornerSize(bottom), CornerSize(bottom))
        val outline = shape.createOutline(Size(w, h), LayoutDirection.Ltr, Density(1f))
        return androidx.compose.ui.graphics.Path().apply { addOutline(outline) }.asAndroidPath()
    }
}
