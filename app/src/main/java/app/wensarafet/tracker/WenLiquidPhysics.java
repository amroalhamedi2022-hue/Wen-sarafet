package app.wensarafet.tracker;

/**
 * Locked Kit optical/spring constants and lightweight damped spring math.
 * Used only while an active touch/release gesture is in flight; never runs idle loops.
 */
final class WenLiquidPhysics {
    static final float BUTTON_STIFFNESS = 420f, BUTTON_DAMPING = .56f;
    static final float NAV_STIFFNESS = 460f, NAV_DAMPING = .74f;
    static final float TAB_POS_STIFFNESS = 340f, TAB_POS_DAMPING = .68f;
    static final float MAGNETIC_STIFFNESS = 310f, MAGNETIC_DAMPING = .66f;
    static final float STRETCH_STIFFNESS = 280f, STRETCH_DAMPING_COEFF = 24f;

    static final float MAGNIFICATION = 1.15f;
    static final float EDGE_REFRACTION = .135f;

    static final float PRESS_SCALE_X = 1.038f;
    static final float PRESS_SCALE_Y = .912f;
    static final float MAX_MAGNETIC_DP = 9.0f;
    static final float MAX_TILT_DEG = 6.5f;

    private WenLiquidPhysics() {}

    static float spring(float fraction, float stiffness, float damping, float seconds) {
        if (fraction <= 0f) return 0f;
        if (fraction >= 1f) return 1f;
        double w = Math.sqrt(stiffness), wd = w * Math.sqrt(1 - damping * damping), t = fraction * seconds;
        double v = 1 - Math.exp(-damping * w * t) * (Math.cos(wd * t) + damping * w / wd * Math.sin(wd * t));
        return (float) Math.max(0, Math.min(1.12, v));
    }

    /** Damping coefficient c = 2 * zeta * sqrt(k) for semi-implicit spring integration. */
    static float dampingCoeff(float stiffness, float dampingRatio) {
        return 2f * dampingRatio * (float) Math.sqrt(stiffness);
    }
}
