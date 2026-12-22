package org.telegram.ui.Components;

import android.animation.TimeInterpolator;

/** View-side timing adapter based on Glasmio v0.1.6's documented iOS alert/sheet models.
 * The menu curve is an approximation, not Glasmio's two-lobe morph renderer.
 * See https://github.com/NEORUAA/Glasmio (Apache-2.0).
 */
public final class GlasmioWindowMotion {
    private GlasmioWindowMotion() {}

    private static TimeInterpolator criticallyDamped(double omega, double seconds) {
        return t -> {
            if (t <= 0f) return 0f;
            if (t >= 1f) return 1f;
            double x = omega * seconds * t;
            return (float) (1.0 - (1.0 + x) * Math.exp(-x));
        };
    }

    public static final TimeInterpolator ALERT = criticallyDamped(22.854984466344746, 0.404);
    public static final TimeInterpolator SHEET = criticallyDamped(2.0 * Math.PI / 0.3441442326, 0.506);
    public static final TimeInterpolator MENU = t -> {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        double x = t * 9.0;
        return (float) (1.0 - Math.exp(-x * 0.76) *
            (Math.cos(x * 0.65) + 0.76 / 0.65 * Math.sin(x * 0.65)));
    };
}
