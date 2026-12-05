package org.telegram.liquidglass

import android.graphics.Canvas

/**
 * A tab with a badge (the unread counter) that [LiquidTabBarView] draws above the drop.
 *
 * Painted with the tab, the badge was cut off by the tab's capsule-shaped slot, and under the
 * drop it came out in the accent color, the number lost in a plain circle. So while the bar paints
 * the tab, the tab only cuts the badge's outline (the gap around it) out of its icon, and the bar
 * draws the badge itself on top of everything, inside the bar's capsule.
 */
interface LiquidTabBadge {
    /** While true, the tab cuts out the place of its badge but leaves the badge to [drawLiquidBadge]. */
    fun setLiquidBadgeApart(apart: Boolean)

    /** Draws only the badge, in the tab's own coordinates. */
    fun drawLiquidBadge(canvas: Canvas)
}
